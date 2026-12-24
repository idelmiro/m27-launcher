#!/bin/bash
# Estica a área de jogos (partição "user", /sdcard do console) até o fim do cartão, pelo leitor do PC.
#
# O cartão cópia veio da imagem de 16 GB: no Android a partição user já vai até o fim do cartão
# (mtdparts "-@0x00284000(user)"), mas o ext4 dentro dela ficou com o tamanho antigo (~13,4 GB).
# Este script:
#   1. confere que é um cartão do M27 (bloco parameter da Rockchip, ext4 na user, nada montado);
#   2. guarda no PC (backups/) os primeiros 4 MiB do cartão (MBR, IDB) e o bloco parameter;
#   3. e2fsck -f -p  (confere o ext4; para se achar erro que precise de decisão);
#   4. resize2fs até o fim do cartão (nunca além de --limite-kb, o tamanho que o Android vê);
#   5. e2fsck -f -n  (confere de novo, só leitura);
#   6. ajusta a 1ª entrada do MBR para ir até o fim (mesmo início e tipo), para o PC ver tudo.
# Não apaga nem move nenhum arquivo. Nada fora da partição user é alterado, exceto os 4 bytes
# do tamanho (e o CHS final) na 1ª entrada do MBR.
#
# Uso:
#   sudo tools/esticar-cartao.sh /dev/sdX [--limite-kb N]            faz
#   tools/esticar-cartao.sh /dev/sdX|imagem.img [--limite-kb N] --dry-run   só confere e mostra
#   (também funciona numa imagem .img de teste, sem sudo, se o arquivo for seu)
set -euo pipefail

ALVO="${1:-}"
shift || true
DRY=0
LIMITE_KB=0
while [ $# -gt 0 ]; do
    case "$1" in
        --dry-run) DRY=1 ;;
        --limite-kb) LIMITE_KB="${2:-}"; shift ;;
        --limite-kb=*) LIMITE_KB="${1#*=}" ;;
        *) echo "Recusado: opção desconhecida: $1" >&2; exit 1 ;;
    esac
    shift
done

RAIZ="$(cd "$(dirname "$0")/.." && pwd)"
BK="$RAIZ/backups"
INICIO=2646016                        # setor da user no cartão: 0x2000 (base do SD) + 0x284000
OFF=$((INICIO * 512))

falha() { echo "Recusado: $*" >&2; exit 1; }

[ -n "$ALVO" ] || falha "informe o cartão, ex.: /dev/sdd"
case "$ALVO" in /dev/nvme*) falha "$ALVO é um disco NVMe, não um cartão.";; esac
if lsblk -nrso PATH "$(findmnt -nvo SOURCE /)" 2>/dev/null | grep -qxF "$ALVO"; then falha "$ALVO é o disco do sistema."; fi
case "$ALVO" in /dev/*[0-9]) falha "informe o disco inteiro (ex.: /dev/sdd), não a partição.";; esac
[[ "$LIMITE_KB" =~ ^[0-9]+$ ]] || falha "--limite-kb precisa ser um número."

if [ -b "$ALVO" ]; then
    SETORES=$(cat "/sys/class/block/$(basename "$ALVO")/size")
    if lsblk -n -o MOUNTPOINTS "$ALVO" | grep -q '[^[:space:]]'; then
        falha "$ALVO tem partição montada; desmonte antes (ou ejete no gerenciador de arquivos)."
    fi
    [ $DRY = 1 ] || [ "$(id -u)" = 0 ] || falha "rode com sudo."
elif [ -f "$ALVO" ]; then
    SETORES=$(( $(stat -c %s "$ALVO") / 512 ))
else
    falha "$ALVO não é dispositivo nem imagem."
fi
[ -r "$ALVO" ] || falha "não consigo ler $ALVO (para um dispositivo, use sudo)."

echo "== Conferindo $ALVO ($SETORES setores, $((SETORES / 2048)) MiB)"
PARAM=$(dd if="$ALVO" bs=512 skip=8192 count=4 status=none | tr -d '\0')
echo "$PARAM" | grep -aq "MACHINE_MODEL" || falha "não achei o bloco 'parameter' da Rockchip no setor 8192."
echo "$PARAM" | grep -aq -- "-@0x00284000(user)" || falha "o parameter não tem a partição user em -@0x00284000 (layout diferente)."
echo "ok  parameter da Rockchip; Android usa a user de 0x284000 até o fim do cartão"
MAGIC=$(dd if="$ALVO" bs=1 skip=$((OFF + 1080)) count=2 status=none | od -An -tx1 | tr -d ' \n')
[ "$MAGIC" = "53ef" ] || falha "não achei ext4 na partição user (setor $INICIO)."
MBR=$(dd if="$ALVO" bs=512 count=1 status=none | od -An -tx1 -v | tr -d ' \n')
[ "${MBR:1020:4}" = "55aa" ] || falha "MBR sem assinatura 55aa."
le32() { local h="${MBR:$1:8}"; echo $((16#${h:6:2}${h:4:2}${h:2:2}${h:0:2})); }
TIPO="${MBR:900:2}"; MBR_INI=$(le32 908); MBR_TAM=$(le32 916)
[ "$MBR_INI" = "$INICIO" ] || falha "a 1ª entrada do MBR começa em $MBR_INI, esperava $INICIO."
echo "ok  MBR: 1ª entrada tipo 0x$TIPO, setores $MBR_INI a $((MBR_INI + MBR_TAM - 1))"

# debugfs aceita "arquivo?offset=N"; e2fsck/resize2fs não (por isso o loop logo abaixo).
STATS=$(debugfs -R stats "$ALVO?offset=$OFF" 2>/dev/null) || falha "debugfs não leu o ext4 da user."
BLOCOS=$(echo "$STATS" | awk -F: '/^Block count:/{gsub(/ /,"",$2); print $2}')
BS=$(echo "$STATS" | awk -F: '/^Block size:/{gsub(/ /,"",$2); print $2}')
LIVRES=$(echo "$STATS" | awk -F: '/^Free blocks:/{gsub(/ /,"",$2); print $2}')
RESGDT=$(echo "$STATS" | awk -F: '/^Reserved GDT blocks:/{gsub(/ /,"",$2); print $2}')
[ "$BS" = 4096 ] || falha "bloco do ext4 é $BS, esperava 4096."
echo "ok  ext4: $BLOCOS blocos ($((BLOCOS / 256)) MiB), $((LIVRES / 256)) MiB livres, $RESGDT blocos GDT reservados"

NOVO_SET=$((SETORES - INICIO))
if [ "$LIMITE_KB" -gt 0 ] && [ $((LIMITE_KB * 2)) -lt $NOVO_SET ]; then NOVO_SET=$((LIMITE_KB * 2)); fi
NOVO_BLOCOS=$((NOVO_SET / 8))
NOVO_SET=$((NOVO_BLOCOS * 8))
[ $NOVO_BLOCOS -gt $BLOCOS ] || falha "o ext4 já ocupa o espaço todo ($BLOCOS blocos); nada a fazer."
echo
echo "Passaria de $((BLOCOS / 256)) MiB para $((NOVO_BLOCOS / 256)) MiB (+$(((NOVO_BLOCOS - BLOCOS) / 256)) MiB)."
echo "MBR: 1ª entrada passaria a ter $NOVO_SET setores (fim no setor $((INICIO + NOVO_SET - 1)))."

if [ $DRY = 1 ]; then
    echo
    echo "Faria:"
    echo "  dd dos primeiros 4 MiB e do parameter para $BK/"
    echo "  losetup -f --show -o $OFF --sizelimit $((NOVO_SET * 512)) $ALVO   (só a partição user)"
    echo "  e2fsck -f -p /dev/loopN"
    echo "  resize2fs /dev/loopN $NOVO_BLOCOS"
    echo "  e2fsck -f -n /dev/loopN; losetup -d /dev/loopN"
    echo "  gravar o tamanho $NOVO_SET na 1ª entrada do MBR"
    echo "Nada foi gravado."
    exit 0
fi

DATA=$(date +%Y%m%d-%H%M%S)
mkdir -p "$BK"
dd if="$ALVO" of="$BK/cartao-inicio-4MiB-$DATA.bin" bs=512 count=8192 status=none
dd if="$ALVO" of="$BK/cartao-parameter-$DATA.bin" bs=512 skip=8192 count=8192 status=none
[ -n "${SUDO_USER:-}" ] && chown -R "$SUDO_USER:" "$BK"
echo "Cópia dos primeiros setores: $BK/cartao-inicio-4MiB-$DATA.bin"

if [ -n "${M27_TESTE_PARTE:-}" ]; then
    # Só para teste numa imagem: a partição user já extraída num arquivo à parte.
    PART="$M27_TESTE_PARTE"
    [ -f "$PART" ] || falha "M27_TESTE_PARTE não é arquivo."
    truncate -s $((NOVO_SET * 512)) "$PART"
else
    [ -b "$ALVO" ] || falha "sem sudo/dispositivo, use --dry-run."
    PART=$(losetup -f --show -o "$OFF" --sizelimit $((NOVO_SET * 512)) "$ALVO")
    trap 'losetup -d "$PART" 2>/dev/null || true' EXIT
fi
echo "Partição user em $PART"

echo "== 1/4 conferindo o ext4 (e2fsck)"
set +e
e2fsck -f -p "$PART"
RC=$?
set -e
[ $RC -lt 4 ] || falha "o e2fsck achou erros que precisam de decisão (código $RC). Nada foi esticado."

echo "== 2/4 esticando (resize2fs) — pode levar alguns minutos"
resize2fs "$PART" "$NOVO_BLOCOS"

echo "== 3/4 conferindo de novo (só leitura)"
e2fsck -f -n "$PART"
FIM=$(dumpe2fs -h "$PART" 2>/dev/null | awk -F: '/^Block count:/{gsub(/ /,"",$2); print $2}')
[ -z "${M27_TESTE_PARTE:-}" ] && { losetup -d "$PART"; trap - EXIT; }

echo "== 4/4 ajustando o MBR"
h=$(printf '%08x' "$NOVO_SET")
printf "\\x${h:6:2}\\x${h:4:2}\\x${h:2:2}\\x${h:0:2}" | dd of="$ALVO" bs=1 seek=458 conv=notrunc status=none
printf '\xfe\xff\xff' | dd of="$ALVO" bs=1 seek=451 conv=notrunc status=none
sync
[ -b "$ALVO" ] && { blockdev --rereadpt "$ALVO" 2>/dev/null || true; }

echo
echo "Pronto: a área de jogos agora tem $((FIM / 256)) MiB. Pode ejetar o cartão e voltar com ele ao console."
