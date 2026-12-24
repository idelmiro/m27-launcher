#!/bin/bash
# Instala o M27 Launcher como app de sistema direto no cartão do console, pelo leitor do PC.
#
# Uso:
#   sudo tools/instalar-no-cartao.sh /dev/sdX                instala /system/priv-app/M27Launcher.apk
#   sudo tools/instalar-no-cartao.sh /dev/sdX --adb-rede     instala e liga o ADB por rede (porta 5555)
#   sudo tools/instalar-no-cartao.sh /dev/sdX --sem-adb-rede tira a porta 5555 do build.prop
#   sudo tools/instalar-no-cartao.sh /dev/sdX --remover      apaga /system/priv-app/M27Launcher.apk
#   sudo tools/instalar-no-cartao.sh /dev/sdX --adbd         põe o adbd do próprio ramdisk em /system/xbin/adbd
#                                                            (o init.rc procura lá e o arquivo não existe)
#   sudo tools/instalar-no-cartao.sh /dev/sdX --sem-adbd     tira /system/xbin/adbd
#   Opções podem ser combinadas, ex.: --sem-adb-rede --adbd (sem reinstalar o APK:
#   com --adbd, --sem-adbd ou --sem-adb-rede o APK não é instalado; rode o script sem opções para isso).
#   Qualquer um com --dry-run no fim só confere e mostra o que faria (sem sudo serve para uma imagem .img).
#
# Mexe só na partição system do layout Rockchip (setor 0x186000, 512 MiB): o APK, o ajudante de boot e,
# conforme as opções, uma linha do build.prop e o adbd (tirado do ramdisk do próprio cartão). Antes de mudar o build.prop, guarda o original em backups/ no PC.
set -euo pipefail

ALVO="${1:-}"
shift || true
ACAO=instalar
ADB=nada
ADBD=nada
DRY=0
for a in "$@"; do
    case "$a" in
        --remover) ACAO=remover ;;
        --adb-rede) ADB=ligar ;;
        --sem-adb-rede) ADB=desligar; [ "$ACAO" = instalar ] && ACAO=nada ;;
        --adbd) ADBD=instalar; [ "$ACAO" = instalar ] && ACAO=nada ;;
        --sem-adbd) ADBD=remover; [ "$ACAO" = instalar ] && ACAO=nada ;;
        --dry-run) DRY=1 ;;
        *) echo "Recusado: opção desconhecida: $a" >&2; exit 1 ;;
    esac
done

RAIZ="$(cd "$(dirname "$0")/.." && pwd)"
APK="$RAIZ/app/build/outputs/apk/debug/app-debug.apk"
BK="$RAIZ/backups"
OFF=$((0x186000 * 512))
LIM=$((0x100000 * 512))
MNT=/mnt/m27sys
DEST=priv-app/M27Launcher.apk          # priv-app: Reiniciar/Desligar do menu START
OLD_DEST=app/M27Launcher.apk           # local das versões até a 0.3.x
HELPER_SRC="$RAIZ/tools/m27-ajudante.sh"
HELPER_DEST=etc/install-recovery.sh    # o init de fábrica roda como root no boot
LINHA="service.adb.tcp.port=5555"
BOOT=$((0xC000))                         # partição boot: cabeçalho KRNL (8 bytes) + ramdisk gzip
ADBD_SRC=""                              # /sbin/adbd, extraído do ramdisk do próprio cartão
ADBD_SHA=40839e13ce40af631a2227ff651731dff4740835c64a20d01ed08e5019021c1c
ADBD_DEST=xbin/adbd

falha() { echo "Recusado: $*" >&2; exit 1; }

[ -n "$ALVO" ] || falha "informe o dispositivo do cartão, ex.: /dev/sdd"
case "$ALVO" in /dev/nvme*) falha "$ALVO é um disco NVMe, não um cartão.";; esac
if lsblk -nrso PATH "$(findmnt -nvo SOURCE /)" 2>/dev/null | grep -qxF "$ALVO"; then falha "$ALVO é o disco do sistema."; fi
case "$ALVO" in /dev/*[0-9]) falha "informe o disco inteiro (ex.: /dev/sdd), não a partição.";; esac
if [ $DRY = 1 ]; then
    [ -r "$ALVO" ] || falha "não consigo ler $ALVO (para um dispositivo, use sudo)."
else
    [ -b "$ALVO" ] || falha "$ALVO não é um dispositivo de bloco."
    [ "$(id -u)" = 0 ] || falha "rode com sudo."
    if lsblk -n -o MOUNTPOINTS "$ALVO" | grep -q '[^[:space:]]'; then
        falha "$ALVO tem partição montada; desmonte antes."
    fi
fi

echo "== Conferindo $ALVO"
dd if="$ALVO" bs=512 skip=8192 count=2 status=none | grep -aq "MACHINE_MODEL" \
    || falha "não achei o bloco 'parameter' da Rockchip no setor 8192."
echo "ok  bloco parameter da Rockchip"
MAGIC=$(dd if="$ALVO" bs=1 skip=$((OFF + 1080)) count=2 status=none | od -An -tx1 | tr -d ' \n')
[ "$MAGIC" = "53ef" ] || falha "não achei ext4 na partição system (offset $OFF)."
echo "ok  ext4 na partição system (offset $OFF, $LIM bytes)"
[ "$ACAO" != instalar ] || [ -f "$APK" ] || falha "APK não encontrado: $APK"
if [ "$ADBD" = instalar ]; then
    command -v cpio >/dev/null || falha "falta o programa cpio (instale o pacote cpio)."
    TMPD="$(mktemp -d)"
    trap 'rm -rf "$TMPD"' EXIT
    dd if="$ALVO" of="$TMPD/boot" bs=512 skip=$BOOT count=32768 status=none
    [ "$(head -c 4 "$TMPD/boot")" = KRNL ] || falha "não achei o ramdisk (KRNL) na partição boot."
    TAM=$(od -An -tu4 -j4 -N4 "$TMPD/boot" | tr -d ' ')
    dd if="$TMPD/boot" bs=4M iflag=skip_bytes,count_bytes skip=8 count="$TAM" status=none | gzip -dc > "$TMPD/ramdisk" \
        || falha "não consegui descompactar o ramdisk do cartão."
    ADBD_SRC="$TMPD/adbd"
    cpio -i --quiet --to-stdout sbin/adbd < "$TMPD/ramdisk" > "$ADBD_SRC" || falha "não consegui ler o ramdisk do cartão."
    [ "$(sha256sum "$ADBD_SRC" | cut -d' ' -f1)" = "$ADBD_SHA" ] \
        || falha "o /sbin/adbd do ramdisk deste cartão não é o do M27 testado (sha256 diferente)."
    echo "ok  adbd extraído do ramdisk do cartão (sha256 confere)"
fi

if [ $DRY = 1 ]; then
    PROP=$(debugfs -R "cat /build.prop" "$ALVO?offset=$OFF" 2>/dev/null || true)
    echo "$PROP" | grep -q "ro.board.platform=rk3188" || falha "build.prop não é do RK3188."
    echo "ok  build.prop do RK3188"
    LIVRE=$(debugfs -R "stats" "$ALVO?offset=$OFF" 2>/dev/null | awk '/^Free blocks:/{print $3*4}')
    echo "ok  espaço livre na system: ${LIVRE} KiB"
    if debugfs -R "stat /$DEST" "$ALVO?offset=$OFF" 2>/dev/null | grep -q "Inode:"; then
        echo "--  /system/$DEST já existe (a versão anterior iria para backups/ no PC)"
    else
        echo "--  /system/$DEST ainda não existe"
    fi
    if echo "$PROP" | grep -q "^service.adb.tcp.port="; then
        echo "--  build.prop já tem: $(echo "$PROP" | grep '^service.adb.tcp.port=')"
    else
        echo "--  build.prop não tem service.adb.tcp.port"
    fi
    echo
    echo "Faria, com sudo:"
    echo "  mount -o loop,offset=$OFF,sizelimit=$LIM $ALVO $MNT"
    case "$ACAO" in
        instalar) echo "  install -m 0644 -o 0 -g 0 $APK $MNT/$DEST   ($(stat -c %s "$APK") bytes)"
                  echo "  rm $MNT/$OLD_DEST (se existir, com cópia em backups/)"
                  echo "  install -m 0755 -o 0 -g 0 $HELPER_SRC $MNT/$HELPER_DEST";;
        remover) echo "  rm $MNT/$DEST";;
    esac
    case "$ADB" in
        ligar) echo "  copiar build.prop para $BK/ e acrescentar: $LINHA";;
        desligar) echo "  copiar build.prop para $BK/ e tirar a linha service.adb.tcp.port";;
    esac
    case "$ADBD" in
        instalar) echo "  install -m 0755 -o 0 -g 2000 <adbd do ramdisk do cartão> $MNT/$ADBD_DEST";;
        remover) echo "  rm $MNT/$ADBD_DEST";;
    esac
    if debugfs -R "stat /$ADBD_DEST" "$ALVO?offset=$OFF" 2>/dev/null | grep -q "Inode:"; then
        echo "--  /system/$ADBD_DEST já existe"
    else
        echo "--  /system/$ADBD_DEST não existe"
    fi
    echo "  sync; umount $MNT   (o loop é liberado sozinho ao desmontar)"
    echo "Nada foi montado nem gravado."
    exit 0
fi

mkdir -p "$MNT"
mount -o loop,offset=$OFF,sizelimit=$LIM "$ALVO" "$MNT"
limpar() { [ -z "${TMPD:-}" ] || rm -rf "$TMPD"; sync; umount "$MNT" 2>/dev/null || true; rmdir "$MNT" 2>/dev/null || true; }
trap limpar EXIT
grep -q "ro.board.platform=rk3188" "$MNT/build.prop" || falha "build.prop não é do RK3188."

guardar() {  # guarda um arquivo do cartão em backups/ no PC
    mkdir -p "$BK"
    cp "$1" "$BK/$2-$(date +%Y%m%d-%H%M%S)$3"
    [ -n "${SUDO_USER:-}" ] && chown -R "$SUDO_USER:" "$BK"
    echo "Cópia de segurança: $BK/"
}

case "$ACAO" in
    remover)
        rm -f "$MNT/$DEST" "$MNT/$OLD_DEST" "$MNT/$HELPER_DEST"
        echo "Removido /system/$DEST. ATENÇÃO: o GameTemplate foi desativado pelo ADB; antes de remover, rode: adb shell pm enable com.emu/com.junction.fire.gametemplate.GameTemplate"
        ;;
    instalar)
        # Um .apk extra em /system/app seria instalado, por isso a versão anterior vai para o PC.
        [ -f "$MNT/$DEST" ] && guardar "$MNT/$DEST" M27Launcher .apk
        [ -f "$MNT/$OLD_DEST" ] && { guardar "$MNT/$OLD_DEST" M27Launcher-app .apk; rm -f "$MNT/$OLD_DEST"; }
        install -m 0644 -o 0 -g 0 "$APK" "$MNT/$DEST"
        install -m 0755 -o 0 -g 0 "$HELPER_SRC" "$MNT/$HELPER_DEST"
        ls -l "$MNT/$DEST" "$MNT/$HELPER_DEST"
        echo "Instalado. Na próxima inicialização o M27 Launcher vira a tela inicial."
        ;;
esac

case "$ADB" in
    ligar)
        if grep -q "^$LINHA$" "$MNT/build.prop"; then
            echo "build.prop já tem $LINHA"
        else
            guardar "$MNT/build.prop" build.prop .orig
            sed -i '/^service\.adb\.tcp\.port=/d' "$MNT/build.prop"
            printf '\n# M27 Launcher: ADB por rede\n%s\n' "$LINHA" >> "$MNT/build.prop"
            chmod 0644 "$MNT/build.prop"
            echo "build.prop: acrescentado $LINHA"
        fi
        ;;
    desligar)
        if grep -q "^service\.adb\.tcp\.port=" "$MNT/build.prop"; then
            guardar "$MNT/build.prop" build.prop .orig
            sed -i '/^# M27 Launcher: ADB por rede$/d; /^service\.adb\.tcp\.port=/d' "$MNT/build.prop"
            echo "build.prop: tirado service.adb.tcp.port"
        else
            echo "build.prop não tinha service.adb.tcp.port"
        fi
        ;;
esac

case "$ADBD" in
    instalar)
        install -m 0755 -o 0 -g 2000 "$ADBD_SRC" "$MNT/$ADBD_DEST"
        ls -l "$MNT/$ADBD_DEST"
        echo "adbd instalado: o init passa a iniciá-lo sozinho no boot."
        ;;
    remover)
        rm -f "$MNT/$ADBD_DEST"
        echo "Removido /system/$ADBD_DEST."
        ;;
esac
