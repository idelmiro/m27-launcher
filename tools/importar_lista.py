#!/usr/bin/env python3
"""Converte a lista curada (pasta com as ROMs escolhidas, uma subpasta por sistema) em curadoria/colecao.txt,
cruzando com curadoria/inventario.csv (o que já existe no cartão). Só lê a pasta da lista.

Saídas:
  curadoria/colecao.txt   SISTEMA/arquivo, só jogos que existem no cartão
  curadoria/faltando.csv  itens da lista que não estão no cartão (pasta,item,tamanho_kb,sistema_m27)

Uso: tools/importar_lista.py "/caminho/da/lista"
"""
import collections, csv, os, re, sys

if len(sys.argv) < 2:
    sys.exit('Uso: tools/importar_lista.py "/caminho/da/lista"')
LISTA = sys.argv[1]
BASE = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'curadoria')

# Pasta da lista -> pastas do cartão onde procurar (a primeira é a preferida).
MAPA = {
    'nes': ['NES', 'FC', 'NESH'],
    'snes': ['SNES', 'SFC'],
    'sfc': ['SFC', 'SNES'],
    'gb': ['GB'],
    'gbc': ['GBC'],
    'gba': ['GBA', 'GBAH'],
    'n64': ['N64'],
    'megadrive': ['MEGADRIVE', 'GENESIS', 'GENH'],
    'Sega Genesis Mini': ['GENESIS', 'MEGADRIVE', 'GENH'],
    'mastersystem': ['MASTERSYSTEM'],
    'gamegear': ['GAMEGEAR'],
    'TurboGrafx-16 (PCE)': ['PCENGINE', 'PCENGINECD'],
    'ngpc': ['NGPC', 'NGP'],
    'psx': ['PSX'],
    'dreamcast': ['DREAMCAST'],
    'neogeo': ['ARCADE', 'FBNEO', 'MAME'],
    'cps1': ['CPS1', 'ARCADE', 'FBNEO', 'MAME'],
    'cps2': ['CPS2', 'ARCADE', 'FBNEO', 'MAME'],
    'cps3': ['CPS3', 'ARCADE', 'FBNEO', 'MAME'],
    'mame': ['MAME', 'ARCADE'],
    'mame2003': ['MAME', 'ARCADE'],
    'saturn': [],  # o M27 não tem emulador de Saturn instalado
    'Ports': [],
}
# Sistema do M27 sugerido para itens que faltam (para onde copiar depois).
DESTINO = {k: (v[0] if v else '-') for k, v in MAPA.items()}
NAO_JOGO = re.compile(r'\.(png|jpe?g|gif|bmp|txt|xml|srm|sav|state\d*)$', re.I)
# Pedaços de jogos de disco (cue/bin, ccd/img/sub): só nas pastas de CD; num Mega Drive .bin é o jogo.
PEDACO_DISCO = re.compile(r'\.(ccd|sub|cue|bin|img)$', re.I)
PASTAS_CD = {'psx', 'saturn', 'dreamcast', 'TurboGrafx-16 (PCE)'}
DISCO = re.compile(r'\.(chd|pbp|cue|ccd|m3u|iso)$', re.I)


def norm(s):
    s = os.path.splitext(s)[0]
    s = re.sub(r'\[[^\]]*\]|\([^)]*\)', ' ', s).lower().replace('&', ' and ')
    s = re.sub(r'[^a-z0-9]+', ' ', s)
    s = re.sub(r'\b(the|a|an)\b', ' ', s)
    return ' '.join(s.split())


def itens(pasta):
    """(nome_exibido, tamanho_bytes, nomes_candidatos) por jogo da pasta da lista."""
    raiz = os.path.join(LISTA, pasta)
    for nome in sorted(os.listdir(raiz)):
        p = os.path.join(raiz, nome)
        if os.path.isdir(p):
            if nome.lower() == 'snap':
                continue
            # Jogo de disco em subpasta (cue/bin, ccd/img, chd...): conta como um jogo.
            tam = sum(os.path.getsize(os.path.join(d, f)) for d, _, fs in os.walk(p) for f in fs)
            arquivos = [f for _, _, fs in os.walk(p) for f in fs]
            yield nome + '/', tam, [nome] + arquivos
        elif NAO_JOGO.search(nome) or (pasta in PASTAS_CD and PEDACO_DISCO.search(nome)):
            continue
        else:
            yield nome, os.path.getsize(p), [nome]


def main():
    inv = collections.defaultdict(dict)  # sistema -> {arquivo: kb}
    with open(os.path.join(BASE, 'inventario.csv'), encoding='utf-8') as fh:
        for r in csv.DictReader(fh):
            inv[r['sistema']][r['arquivo']] = int(r['tamanho_kb'])
    norm_idx = {s: collections.defaultdict(list) for s in inv}
    for s, arqs in inv.items():
        for a in arqs:
            norm_idx[s][norm(a)].append(a)

    colecao = collections.OrderedDict()
    faltando = []
    resumo = []
    pastas = sorted(d for d in os.listdir(LISTA) if os.path.isdir(os.path.join(LISTA, d)))
    for pasta in pastas:
        alvos = MAPA.get(pasta)
        if alvos is None:
            print('pasta sem mapeamento:', pasta, file=sys.stderr)
            alvos = []
        achados = falt = 0
        falt_kb = 0
        for exib, tam, cands in itens(pasta):
            hit = None
            for sis in alvos:
                for c in cands:  # 1) mesmo nome de arquivo
                    if c in inv.get(sis, {}):
                        hit = (sis, c)
                        break
                if hit:
                    break
            if not hit:
                for sis in alvos:  # 2) mesmo título, ignorando região/extensão
                    for c in cands:
                        m = norm_idx.get(sis, {}).get(norm(c))
                        if m:
                            hit = (sis, sorted(m)[0])
                            break
                    if hit:
                        break
            if hit:
                colecao.setdefault(hit[0], [])
                if hit[1] not in colecao[hit[0]]:
                    colecao[hit[0]].append(hit[1])
                achados += 1
            else:
                faltando.append((pasta, exib, round(tam / 1024), DESTINO.get(pasta, '-')))
                falt += 1
                falt_kb += tam / 1024
        resumo.append((pasta, achados + falt, achados, falt, falt_kb, bool(alvos)))

    linhas = ['# Coleção do M27 Launcher, gerada da lista curada em: ' + LISTA,
              '# Uma linha por jogo: SISTEMA/arquivo (pasta de /sdcard/roms). Linhas com # são ignoradas.',
              '# Só entram jogos que já existem no cartão; os que faltam estão em faltando.csv.', '']
    for sis in sorted(colecao):
        linhas.append(f'# {sis}: {len(colecao[sis])}')
        linhas += [f'{sis}/{a}' for a in sorted(colecao[sis], key=str.lower)]
        linhas.append('')
    with open(os.path.join(BASE, 'colecao.txt'), 'w', encoding='utf-8') as fh:
        fh.write('\n'.join(linhas))
    with open(os.path.join(BASE, 'faltando.csv'), 'w', newline='', encoding='utf-8') as fh:
        w = csv.writer(fh)
        w.writerow(['pasta_lista', 'item', 'tamanho_kb', 'sistema_m27'])
        w.writerows(faltando)

    print(f'{"pasta da lista":22} {"itens":>5} {"no cartão":>9} {"faltam":>6} {"falta (MB)":>10}  emulador M27')
    for pasta, n, a, f, kb, emu in resumo:
        print(f'{pasta:22} {n:5} {a:9} {f:6} {kb / 1024:10.1f}  {"sim" if emu else "NÃO"}')
    print('TOTAL', sum(r[1] for r in resumo), sum(r[2] for r in resumo), sum(r[3] for r in resumo))
    print('Na coleção, por sistema do M27:', {s: len(v) for s, v in sorted(colecao.items())})
    kb = sum(f[2] for f in faltando if f[3] != '-')
    print(f'Faltando com emulador no M27: {sum(1 for f in faltando if f[3] != "-")} itens, {kb / 1024 / 1024:.2f} GB')
    sem = [f for f in faltando if f[3] == '-']
    print(f'Faltando sem emulador no M27: {len(sem)} itens, {sum(f[2] for f in sem) / 1024 / 1024:.2f} GB')


if __name__ == '__main__':
    main()
