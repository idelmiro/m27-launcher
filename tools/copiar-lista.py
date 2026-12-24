#!/usr/bin/env python3
"""Copia uma lista curada de ROMs (uma subpasta por sistema, no PC) para o cartão do M27 pelo ADB.

As pastas da lista são traduzidas para as pastas que o launcher e os emuladores do console usam
(tabela PASTAS abaixo). Arquivos que não são jogo (.txt, .py, imagens) são pulados. Sistemas sem
emulador no console (Saturn) são pulados.

Depois de copiar:
    - devolve os saves (.srm etc.) do backup feito pelo limpar-roms.py para os jogos de mesmo nome;
    - com --colecao "Nome", grava M27Launcher/colecoes/Nome.txt com todos os jogos copiados.

Uso:
    tools/copiar-lista.py "/caminho/da/lista"              simula (padrão)
    tools/copiar-lista.py "/caminho/da/lista" --copiar     copia de verdade
    opções: --colecao "Minha coleção"   --sem-saves   --sistemas psx,n64 (só estas pastas da lista)
"""
import argparse
import glob
import os
import subprocess
import sys

ADB = os.environ.get("ADB", "adb")
ROMS = "/mnt/internal_sd/roms"
COLECOES = "/mnt/internal_sd/M27Launcher/colecoes"
RAIZ = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))

# Pasta da lista (minúsculas) -> pasta do console. Um valor dict escolhe pela extensão.
PASTAS = {
    "nes": "NES", "famicom": "FC", "fc": "FC",
    "snes": "SNES", "sfc": "SFC", "superfamicom": "SFC",
    "gb": "GB", "gbc": "GBC", "gba": "GBA",
    "megadrive": "MEGADRIVE", "genesis": "GENESIS", "sega genesis mini": "MEGADRIVE", "md": "MEGADRIVE",
    "mastersystem": "MASTERSYSTEM", "sms": "MASTERSYSTEM",
    "gamegear": "GAMEGEAR", "gg": "GAMEGEAR",
    "ngp": "NGP", "ngpc": "NGPC",
    "psx": "PSX", "ps1": "PSX", "psp": "PSP",
    "n64": "N64", "dreamcast": "DREAMCAST",
    "neogeo": "ARCADE", "arcade": "ARCADE", "fbneo": "FBNEO", "mame": "MAME",
    "cps1": "CPS1", "cps2": "CPS2", "cps3": "CPS3",
    "wonderswan": "WONDERSWAN", "wonderswancolor": "WONDERSWANCOLOR",
    "atari2600": "ATARI2600", "atari5200": "ATARI5200", "atari7800": "ATARI7800", "lynx": "ATARILYNX",
    "pcengine": "PCENGINE", "pcenginecd": "PCENGINECD",
    "turbografx-16 (pce)": {".pce": "PCENGINE", "*": "PCENGINECD"},
}
SEM_EMULADOR = {"saturn"}
PULAR_EXT = {".txt", ".py", ".png", ".jpg", ".jpeg", ".xml", ".nfo", ".md5", ".sfv", ".db", ".ini", ".url"}
SAVES = (".srm", ".sav", ".eep", ".rtc")
# Arquivos que acompanham outro (o .cue/.ccd é o que se abre; .bin/.img/.sub vão junto, mesma pasta).


def adb(*args):
    return subprocess.run([ADB, *args], capture_output=True)


def livre_kb():
    out = adb("shell", "/system/bin/busybox df -k /mnt/internal_sd | /system/bin/busybox tail -n 1").stdout.decode().split()
    return int(out[-3]) if len(out) >= 3 and out[-3].isdigit() else 0


def destino(pasta_lista, arquivo):
    alvo = PASTAS.get(pasta_lista.lower())
    if isinstance(alvo, dict):
        ext = os.path.splitext(arquivo)[1].lower()
        return alvo.get(ext, alvo["*"])
    return alvo


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("lista", help="pasta da lista curada (uma subpasta por sistema)")
    ap.add_argument("--copiar", action="store_true", help="copia de verdade (sem isso só simula)")
    ap.add_argument("--colecao", help="cria/substitui esta coleção com os jogos copiados")
    ap.add_argument("--sem-saves", action="store_true", help="não devolve os saves do backup")
    ap.add_argument("--sistemas", help="só estas pastas da lista, separadas por vírgula")
    a = ap.parse_args()

    so = set(s.strip().lower() for s in a.sistemas.split(",")) if a.sistemas else None
    plano, pulados = [], []
    for sub in sorted(os.listdir(a.lista)):
        caminho = os.path.join(a.lista, sub)
        if not os.path.isdir(caminho) or (so and sub.lower() not in so):
            continue
        if sub.lower() in SEM_EMULADOR or sub.lower() not in PASTAS:
            n = sum(len(f) for _, _, f in os.walk(caminho))
            pulados.append("%s (%d arquivos): %s" % (sub, n, "sem emulador no console" if sub.lower() in SEM_EMULADOR
                                                     else "pasta sem correspondência na tabela"))
            continue
        for raiz, _, arquivos in os.walk(caminho):
            for arq in sorted(arquivos):
                if arq.startswith(".") or os.path.splitext(arq)[1].lower() in PULAR_EXT:
                    continue
                local = os.path.join(raiz, arq)
                plano.append((local, destino(sub, arq), arq, os.path.getsize(local)))

    total = sum(p[3] for p in plano)
    por = {}
    for _, d, _, t in plano:
        n, s = por.get(d, (0, 0))
        por[d] = (n + 1, s + t)
    print("Pasta do console      arquivos   tamanho")
    for d in sorted(por):
        print("  %-18s %8d %8.1f MB" % (d, por[d][0], por[d][1] / 1048576.0))
    for p in pulados:
        print("  pulado: " + p)
    livre = livre_kb() * 1024
    print("\nTotal: %d arquivos, %.2f GB. Livre no cartão: %.2f GB." % (len(plano), total / 1073741824.0, livre / 1073741824.0))
    if total > livre - 200 * 1048576:
        print("NÃO CABE (deixo 200 MB de folga). Escolha menos sistemas com --sistemas ou limpe antes.")
        if a.copiar:
            sys.exit(1)

    if not a.copiar:
        print("Simulação: nada foi copiado. Use --copiar para copiar de verdade.")
        return

    feitos = []
    for i, (local, d, arq, tam) in enumerate(plano, 1):
        adb("shell", "mkdir -p '%s/%s'" % (ROMS, d))
        r = adb("push", local, "%s/%s/%s" % (ROMS, d, arq))
        if r.returncode != 0:
            print("  falha: %s -> %s: %s" % (arq, d, r.stderr.decode().strip()))
            continue
        feitos.append((d, arq))
        print("  [%d/%d] %s/%s" % (i, len(plano), d, arq))

    if not a.sem_saves:
        backups = sorted(glob.glob(os.path.join(RAIZ, "backups", "saves-*")))
        if backups:
            b = backups[-1]
            bases = {}
            for d, arq in feitos:
                bases.setdefault(d, set()).add(os.path.splitext(arq)[0].lower())
            devolvidos = 0
            for sis in os.listdir(b):
                for sv in os.listdir(os.path.join(b, sis)):
                    base, ext = os.path.splitext(sv)
                    if ext.lower() in SAVES and base.lower() in bases.get(sis, ()):
                        if adb("push", os.path.join(b, sis, sv), "%s/%s/%s" % (ROMS, sis, sv)).returncode == 0:
                            devolvidos += 1
            print("Saves devolvidos de %s: %d" % (b, devolvidos))

    if a.colecao:
        jogos = [(d, arq) for d, arq in feitos if not arq.lower().endswith((".bin", ".img", ".sub"))]
        txt = os.path.join(RAIZ, "backups", "colecao-nova.txt")
        with open(txt, "w", encoding="utf-8") as f:
            f.write("# Coleção \"%s\" do M27 Launcher, gerada de: %s\n" % (a.colecao, a.lista))
            f.write("# Uma linha por jogo: SISTEMA/arquivo (pasta de /sdcard/roms). Linhas com # são ignoradas.\n")
            for d, arq in jogos:
                f.write("%s/%s\n" % (d, arq))
        alvo = "%s/%s.txt" % (COLECOES, a.colecao)
        adb("shell", "[ -f '%s' ] && cp '%s' '%s.antes'" % (alvo, alvo, alvo))
        adb("push", txt, alvo)
        adb("shell", "chmod 666 '%s'" % alvo)
        print("Coleção \"%s\" gravada com %d jogos (a anterior ficou como .txt.antes)." % (a.colecao, len(jogos)))
    adb("shell", "sync")
    print("Pronto. No launcher: START > Atualizar jogos.")


if __name__ == "__main__":
    main()
