#!/bin/bash
# Tira uma captura da tela do M27 pelo ADB (o sistema não tem o comando screencap).
# Lê /dev/graphics/fb0 (600x1024 em retrato, linha de 608 px, BGRA) e gira para paisagem.
# Uso: tools/captura.sh [arquivo.png]   (padrão: shots/m27-<data>.png)
set -euo pipefail
RAIZ="$(cd "$(dirname "$0")/.." && pwd)"
ADB="${ADB:-adb}"
OUT="${1:-$RAIZ/shots/m27-$(date +%Y%m%d-%H%M%S).png}"
mkdir -p "$(dirname "$OUT")"
TMP="$(mktemp)"
trap 'rm -f "$TMP"' EXIT
"$ADB" shell "cat /dev/graphics/fb0 > /data/local/tmp/m27fb.raw"
"$ADB" pull -q /data/local/tmp/m27fb.raw "$TMP" >/dev/null
"$ADB" shell rm /data/local/tmp/m27fb.raw
python3 -I - "$TMP" "$OUT" <<'PY'
import sys
from PIL import Image
d = open(sys.argv[1], "rb").read()
stride = 608 * 4
h = min(len(d) // stride, 1024)
im = Image.frombuffer("RGBA", (600, h), d[:h * stride], "raw", "BGRA", stride, 1).convert("RGB")
im.rotate(90, expand=True).save(sys.argv[2])
PY
echo "$OUT"
