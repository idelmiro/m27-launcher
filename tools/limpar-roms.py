#!/usr/bin/env python3
"""Tira as ROMs de fábrica do cartão do M27 (pelo ADB), deixando só o que os emuladores precisam.

Em /sdcard/roms/<SISTEMA>/ apaga tudo (ROMs, images/, media/, gamelist.xml, saves dos jogos de fábrica)
MENOS:
    - as pastas dos sistemas (ficam vazias, prontas para a lista nova)
    - BIOS: neogeo.zip e pgm.zip (Neo Geo e PGM, usados pelos cores de arcade)
    - pastas de configuração dos emuladores: fba, mame2016, mame2003, mame2003-plus, Mupen64plus
Fora de roms/ não mexe em nada: cores, configs_M27 (BIOS do PS1 em .res), RetroArch, iroms,
M27Launcher (coleções, estados, favoritos).

Antes de apagar, copia para o PC todos os saves que estão junto das ROMs (.srm .sav .state .fs .nv
.tcxs .eep .rtc), em backups/saves-<data>/, para o copiar-lista.py devolver os dos
jogos que voltarem.

Uso:
    tools/limpar-roms.py            simula: mostra o que apagaria, quanto espaço libera (padrão)
    tools/limpar-roms.py --apagar   apaga de verdade (não tem lixeira: o backup das ROMs de fábrica
                                    é a imagem m27-stock.img / o cartão original)
"""
import argparse
import datetime
import os
import subprocess
import sys

ADB = os.environ.get("ADB", "adb")
ROMS = "/mnt/internal_sd/roms"
BB = "/system/bin/busybox"
MANTER_ARQ = {"neogeo.zip", "pgm.zip"}
MANTER_DIR = {"fba", "mame2016", "mame2003", "mame2003-plus", "mupen64plus"}
SAVES = (".srm", ".sav", ".state", ".fs", ".nv", ".tcxs", ".eep", ".rtc")
RAIZ = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))


def sh(cmd):
    r = subprocess.run([ADB, "shell", cmd], capture_output=True)
    return r.stdout.decode("utf-8", "replace").replace("\r", "")


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--apagar", action="store_true", help="apaga de verdade (sem isso só simula)")
    a = ap.parse_args()

    # Uma linha por entrada: tamanho_KB<TAB>tipo<TAB>caminho. du -sk dá o tamanho de pastas também.
    out = sh("cd %s && for s in */; do s=${s%%/}; for e in \"$s\"/* \"$s\"/.[!.]*; do "
             "[ -e \"$e\" ] || continue; t=f; [ -d \"$e\" ] && t=d; "
             "echo \"$(%s du -sk \"$e\" | %s cut -f1)\t$t\t$e\"; done; done" % (ROMS, BB, BB))
    apagar, manter, saves = [], [], []
    for linha in out.split("\n"):
        partes = linha.split("\t")
        if len(partes) != 3 or not partes[0].isdigit():
            continue
        kb, tipo, caminho = int(partes[0]), partes[1], partes[2]
        nome = caminho.split("/", 1)[1]
        if (tipo == "f" and nome.lower() in MANTER_ARQ) or (tipo == "d" and nome.lower() in MANTER_DIR):
            manter.append((kb, caminho))
            continue
        apagar.append((kb, caminho))
        if tipo == "f" and nome.lower().endswith(SAVES):
            saves.append(caminho)

    total = sum(k for k, _ in apagar)
    df = sh("%s df -k /mnt/internal_sd | %s tail -n 1" % (BB, BB)).split()
    livre = int(df[-3]) if len(df) >= 3 and df[-3].isdigit() else 0
    por_sis = {}
    for kb, c in apagar:
        s = c.split("/", 1)[0]
        n, t = por_sis.get(s, (0, 0))
        por_sis[s] = (n + 1, t + kb)

    lista = os.path.join(RAIZ, "backups", "limpar-roms-lista.txt")
    os.makedirs(os.path.dirname(lista), exist_ok=True)
    with open(lista, "w") as f:
        for kb, c in apagar:
            f.write("%d\t%s\n" % (kb, c))

    print("Sistema               itens   tamanho")
    for s in sorted(por_sis):
        n, t = por_sis[s]
        print("  %-18s %6d %8.1f MB" % (s, n, t / 1024.0))
    print("\nApagaria %d itens, %.2f GB. Lista completa: %s" % (len(apagar), total / 1048576.0, lista))
    print("Fica (BIOS e configs de emulador):")
    for kb, c in manter:
        print("  %s (%d KB)" % (c, kb))
    print("Saves junto das ROMs (vão para o backup no PC antes): %d" % len(saves))
    print("Livre hoje: %.2f GB  ->  depois: %.2f GB" % (livre / 1048576.0, (livre + total) / 1048576.0))

    if not a.apagar:
        print("\nSimulação: nada foi apagado. Use --apagar para apagar de verdade.")
        return

    destino = os.path.join(RAIZ, "backups", "saves-" + datetime.datetime.now().strftime("%Y%m%d-%H%M%S"))
    for c in saves:
        local = os.path.join(destino, c)
        os.makedirs(os.path.dirname(local), exist_ok=True)
        r = subprocess.run([ADB, "pull", "%s/%s" % (ROMS, c), local], capture_output=True)
        if r.returncode != 0:
            sys.exit("Falha copiando o save %s; nada foi apagado. %s" % (c, r.stderr.decode().strip()))
    print("Saves copiados para %s" % destino)

    # Manda a lista para o console e apaga lá (bem mais rápido que um adb shell por arquivo).
    tmp = os.path.join(RAIZ, "backups", "limpar-roms-apagar.txt")
    with open(tmp, "w", encoding="utf-8") as f:
        for _, c in apagar:
            f.write(c + "\n")
    subprocess.run([ADB, "push", tmp, "/data/local/tmp/apagar.txt"], check=True, capture_output=True)
    sh("cd %s && while IFS= read -r e; do rm -rf \"$e\"; done < /data/local/tmp/apagar.txt; "
       "rm /data/local/tmp/apagar.txt; sync" % ROMS)
    df = sh("%s df -k /mnt/internal_sd | %s tail -n 1" % (BB, BB)).split()
    print("Pronto. Livre agora: %.2f GB" % (int(df[-3]) / 1048576.0))
    print("No launcher: START > Atualizar jogos.")


if __name__ == "__main__":
    main()
