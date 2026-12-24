#!/bin/bash
# Copia do cartão do M27 para o PC o que serve para entender um problema no console.
# SÓ LEITURA: usa debugfs sem -w (não monta nada, nem repassa o journal), então o cartão não muda.
#
# Uso:
#   sudo tools/coletar-diag.sh /dev/sdX            copia para coleta/<data>/
#   tools/coletar-diag.sh <imagem ou /dev/sdX> --dry-run   só mostra o que copiaria
set -euo pipefail

ALVO="${1:-}"
DRY=0
[ "${2:-}" = "--dry-run" ] && DRY=1
[ -z "${2:-}" ] || [ $DRY = 1 ] || { echo "Recusado: opção desconhecida: $2" >&2; exit 1; }

RAIZ="$(cd "$(dirname "$0")/.." && pwd)"
SYS=$((0x186000 * 512))     # /system
DATA=$((0x82000 * 512))     # /data (userdata)
CACHE=$((0x42000 * 512))    # /cache
USER_=$((2646016 * 512))    # /sdcard (/mnt/internal_sd)

falha() { echo "Recusado: $*" >&2; exit 1; }

[ -n "$ALVO" ] || falha "informe o dispositivo do cartão, ex.: /dev/sdd"
case "$ALVO" in /dev/nvme*) falha "$ALVO é um disco NVMe, não um cartão.";; esac
if lsblk -nrso PATH "$(findmnt -nvo SOURCE /)" 2>/dev/null | grep -qxF "$ALVO"; then falha "$ALVO é o disco do sistema."; fi
case "$ALVO" in /dev/*[0-9]) falha "informe o disco inteiro (ex.: /dev/sdd), não a partição.";; esac
[ -r "$ALVO" ] || falha "não consigo ler $ALVO (para um dispositivo, use sudo)."
if [ -b "$ALVO" ] && lsblk -n -o MOUNTPOINTS "$ALVO" | grep -q '[^[:space:]]'; then
    falha "$ALVO tem partição montada; desmonte antes."
fi
dd if="$ALVO" bs=512 skip=8192 count=2 status=none | grep -aq "MACHINE_MODEL" \
    || falha "não achei o bloco 'parameter' da Rockchip no setor 8192."
echo "ok  cartão/imagem do M27: $ALVO"

# origem (partição:caminho) e destino dentro da coleta
ITENS=(
    "$SYS:/build.prop|system"
    "$SYS:/app/M27Launcher.apk|system"
    "$DATA:/system/packages.xml|data"
    "$DATA:/system/packages.list|data"
    "$DATA:/system/users/0/package-restrictions.xml|data"
    "$DATA:/system/uiderrors.txt|data"
    "$DATA:/system/dropbox|data"
    "$DATA:/tombstones|data"
    "$DATA:/anr|data"
    "$DATA:/misc/adb|data"
    "$DATA:/misc/wifi|data"
    "$DATA:/data/br.m27.launcher|data"
    "$CACHE:/recovery|cache"
    "$USER_:/M27Launcher|sdcard"
)

if [ $DRY = 1 ]; then
    echo "Copiaria (o que existir), só lendo:"
    for it in "${ITENS[@]}"; do
        src="${it%%|*}"; off="${src%%:*}"; path="${src#*:}"
        if debugfs -R "stat \"$path\"" "$ALVO?offset=$off" 2>/dev/null | grep -q "Inode:"; then st=existe; else st="não existe"; fi
        echo "  [${it##*|}] $path  ($st)"
    done
    echo "Nada foi copiado."
    exit 0
fi

[ "$(id -u)" = 0 ] || [ -f "$ALVO" ] || falha "rode com sudo."
OUT="$RAIZ/coleta/$(date +%Y%m%d-%H%M%S)"
mkdir -p "$OUT"
for it in "${ITENS[@]}"; do
    src="${it%%|*}"; off="${src%%:*}"; path="${src#*:}"; dst="$OUT/${it##*|}"
    mkdir -p "$dst"
    if debugfs -R "stat \"$path\"" "$ALVO?offset=$off" 2>/dev/null | grep -q "Inode:"; then
        debugfs -R "rdump \"$path\" \"$dst\"" "$ALVO?offset=$off" >/dev/null 2>&1 \
            || debugfs -R "dump \"$path\" \"$dst/$(basename "$path")\"" "$ALVO?offset=$off" >/dev/null 2>&1 || true
        echo "ok  ${it##*|}$path"
    else
        echo "--  ${it##*|}$path não existe"
    fi
done

# Listagens úteis
debugfs -R "ls -l /app" "$ALVO?offset=$DATA" > "$OUT/data/ls-data-app.txt" 2>/dev/null || true
debugfs -R "ls -l /dalvik-cache" "$ALVO?offset=$DATA" > "$OUT/data/ls-dalvik-cache.txt" 2>/dev/null || true
debugfs -R "ls -l /app" "$ALVO?offset=$SYS" > "$OUT/system/ls-system-app.txt" 2>/dev/null || true
# Rótulos SELinux (o Android 4.4 usa u:object_r:system_file:s0 na /system)
for f in /build.prop /app/M27Launcher.apk /app/KeyChain.apk; do
    echo "$f: $(debugfs -R "ea_list $f" "$ALVO?offset=$SYS" 2>/dev/null | tr '\n' ' ')"
done > "$OUT/system/selinux-labels.txt"
debugfs -R "stat /build.prop" "$ALVO?offset=$SYS" > "$OUT/system/stat-build.prop.txt" 2>/dev/null || true

# Conferências
{
    APK="$RAIZ/app/build/outputs/apk/debug/app-debug.apk"
    echo "sha256 do APK no cartão:  $(sha256sum "$OUT/system/M27Launcher.apk" 2>/dev/null | cut -d' ' -f1)"
    echo "sha256 do APK compilado:  $(sha256sum "$APK" 2>/dev/null | cut -d' ' -f1)"
    echo; cat "$OUT/system/selinux-labels.txt"
    ULT=$(ls -t "$RAIZ"/backups/build.prop-*.orig 2>/dev/null | head -1 || true)
    if [ -n "$ULT" ]; then
        echo; echo "diff build.prop (backup $ULT -> cartão):"
        diff "$ULT" "$OUT/system/build.prop" || true
    fi
} > "$OUT/conferencia.txt" 2>&1
cat "$OUT/conferencia.txt"

[ -n "${SUDO_USER:-}" ] && chown -R "$SUDO_USER:" "$RAIZ/coleta"
echo
echo "Coleta em: $OUT"
