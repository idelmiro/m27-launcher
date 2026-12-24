#!/usr/bin/env python3
"""Gera curadoria/inventario.csv (sistema,arquivo,tamanho_kb) lendo a pasta roms da partição user
de uma imagem ou cartão do M27, só leitura, com debugfs. Só entram arquivos de jogo."""
import csv, os, re, subprocess, sys

if len(sys.argv) < 2:
    sys.exit('Uso: tools/inventario.py <imagem.img ou /dev/sdX> [saida.csv]')
ALVO = sys.argv[1]
SAIDA = sys.argv[2] if len(sys.argv) > 2 else os.path.join(os.path.dirname(__file__), '..', 'curadoria', 'inventario.csv')
OFF = 1354760192  # setor 2646016 (partição user)
IGNORAR = re.compile(r'\.(db|txt|png|jpe?g|gif|bmp|xml|json|ini|cfg|cht|srm|sav|state\d*|dat|nfo|md5|pdf|sh|lpl|log|fs|nv|hi|flash|tcxs)$', re.I)

def decode(name):
    # debugfs escreve bytes não ASCII como \xNN; volta para UTF-8.
    raw = re.sub(rb'\\x([0-9a-fA-F]{2})', lambda m: bytes([int(m.group(1), 16)]), name.encode('latin-1', 'backslashreplace'))
    return raw.decode('utf-8', 'replace')

def ls(path):
    r = subprocess.run(['debugfs', '-R', f'ls -l "{path}"', f'{ALVO}?offset={OFF}'],
                       capture_output=True, text=True, encoding='latin-1')
    for line in r.stdout.splitlines():
        m = re.match(r'\s*\d+\s+(\d+)\s+\(\d+\)\s+\d+\s+\d+\s+(\d+)\s+\S+\s+\S+\s+(.*)$', line)
        if m:
            yield m.group(1), int(m.group(2)), m.group(3)

rows = []
for mode, _, sistema in ls('/roms'):
    if not mode.startswith('4') or sistema in ('.', '..'):
        continue
    for m2, size, nome in ls('/roms/' + sistema):
        if m2.startswith('4') or nome.startswith('.') or IGNORAR.search(nome):
            continue
        rows.append((sistema, decode(nome), round(size / 1024)))
rows.sort(key=lambda r: (r[0], r[1].lower()))
os.makedirs(os.path.dirname(os.path.abspath(SAIDA)), exist_ok=True)
with open(SAIDA, 'w', newline='', encoding='utf-8') as f:
    w = csv.writer(f)
    w.writerow(['sistema', 'arquivo', 'tamanho_kb'])
    w.writerows(rows)
print(f'{len(rows)} jogos em {SAIDA}')
