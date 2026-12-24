#!/bin/bash
# Copia curadoria/colecao.txt para o cartão do M27, em /M27Launcher/colecao.txt da partição de dados
# (a que o console vê como /sdcard). Só esse arquivo é gravado.
#
# Uso:
#   sudo tools/copiar-colecao.sh /dev/sdX            copia
#   sudo tools/copiar-colecao.sh /dev/sdX --remover  apaga o colecao.txt do cartão (volta a mostrar tudo)
#   tools/copiar-colecao.sh <imagem ou /dev/sdX> --dry-run   só confere e mostra o que faria
set -euo pipefail

ALVO="${1:-}"
ACAO="${2:-copiar}"
RAIZ="$(cd "$(dirname "$0")/.." && pwd)"
LISTA="$RAIZ/curadoria/colecao.txt"
OFF=$((2646016 * 512))          # partição user (setor 2646016), a única da tabela MBR
LIM=$((28070264 * 512))   # tamanho da partição user
MNT=/mnt/m27user
DEST=M27Launcher/colecao.txt

falha() { echo "Recusado: $*" >&2; exit 1; }

case "$ACAO" in copiar|--remover|--dry-run) ;; *) falha "ação desconhecida: $ACAO";; esac
[ -n "$ALVO" ] || falha "informe o dispositivo do cartão, ex.: /dev/sdd"
case "$ALVO" in /dev/nvme*) falha "$ALVO é um disco NVMe, não um cartão.";; esac
if lsblk -nrso PATH "$(findmnt -nvo SOURCE /)" 2>/dev/null | grep -qxF "$ALVO"; then falha "$ALVO é o disco do sistema."; fi
case "$ALVO" in /dev/*[0-9]) falha "informe o disco inteiro (ex.: /dev/sdd), não a partição.";; esac
if [ "$ACAO" = "--dry-run" ]; then
    [ -r "$ALVO" ] || falha "não consigo ler $ALVO (para um dispositivo, use sudo)."
else
    [ -b "$ALVO" ] || falha "$ALVO não é um dispositivo de bloco."
    [ "$(id -u)" = 0 ] || falha "rode com sudo."
    if lsblk -n -o MOUNTPOINTS "$ALVO" | grep -q '[^[:space:]]'; then
        falha "$ALVO tem partição montada; desmonte antes."
    fi
fi
[ "$ACAO" = "--remover" ] || [ -f "$LISTA" ] || falha "não achei $LISTA (rode tools/importar_lista.py)."

echo "== Conferindo $ALVO"
dd if="$ALVO" bs=512 skip=8192 count=2 status=none | grep -aq "MACHINE_MODEL" \
    || falha "não achei o bloco 'parameter' da Rockchip no setor 8192."
echo "ok  bloco parameter da Rockchip"
MAGIC=$(dd if="$ALVO" bs=1 skip=$((OFF + 1080)) count=2 status=none | od -An -tx1 | tr -d ' \n')
[ "$MAGIC" = "53ef" ] || falha "não achei ext4 na partição de dados (offset $OFF)."
echo "ok  ext4 na partição de dados (offset $OFF)"

if [ "$ACAO" = "--dry-run" ]; then
    debugfs -R "ls /roms" "$ALVO?offset=$OFF" 2>/dev/null | grep -q "NES" || falha "não achei /roms/NES na partição de dados."
    echo "ok  pasta roms encontrada"
    if debugfs -R "stat /$DEST" "$ALVO?offset=$OFF" 2>/dev/null | grep -q "Inode:"; then
        echo "--  /sdcard/$DEST já existe (seria substituído)"
    else
        echo "--  /sdcard/$DEST ainda não existe"
    fi
    echo
    echo "Faria, com sudo:"
    echo "  mount -o loop,offset=$OFF,sizelimit=$LIM $ALVO $MNT"
    echo "  install -m 0644 $LISTA $MNT/$DEST   ($(grep -cvE '^\s*(#|$)' "$LISTA") jogos)"
    echo "  sync; umount $MNT"
    echo "Nada foi montado nem gravado."
    exit 0
fi

mkdir -p "$MNT"
mount -o loop,offset=$OFF,sizelimit=$LIM "$ALVO" "$MNT"
limpar() { sync; umount "$MNT" 2>/dev/null || true; rmdir "$MNT" 2>/dev/null || true; }
trap limpar EXIT
[ -d "$MNT/roms" ] && [ -d "$MNT/configs_M27" ] || falha "partição de dados sem roms/ e configs_M27/."

if [ "$ACAO" = "--remover" ]; then
    rm -f "$MNT/$DEST"
    echo "Removido /sdcard/$DEST. O launcher volta a mostrar todos os jogos."
else
    # A pasta é do launcher (ele grava histórico e favoritos nela): se não existir, cria aberta.
    [ -d "$MNT/M27Launcher" ] || install -d -m 0777 "$MNT/M27Launcher"
    install -m 0644 "$LISTA" "$MNT/$DEST"
    ls -l "$MNT/$DEST"
    echo "Copiado. No launcher, START na aba Sistemas alterna entre Coleção e Todos."
fi
