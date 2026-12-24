#!/usr/bin/env python3
"""Baixa capas (box art) para os jogos que estão no cartão do M27 e copia para o console pelo ADB.

De onde vêm: repositórios libretro-thumbnails no GitHub (as mesmas capas do RetroArch), pasta
Named_Boxarts. O índice de cada sistema é lido pela API do GitHub; o nome da ROM é comparado com os
nomes No-Intro do índice: exato, depois sem as tags [..], depois o mesmo jogo em outra região, depois
o nome mais parecido. Arcade (nomes curtos tipo kof98.zip) é traduzido pelo DAT do FBNeo.

Para onde vão: /sdcard/roms/<PASTA>/.capas/<nome da rom sem extensão>.jpg, com 300 px de altura.
Ficam também em capas-cache/ no repositório (não baixa de novo o que já tem).

Uso:
    tools/capas.py                    só lista os jogos (padrão, não baixa capas)
    tools/capas.py --baixar           baixa e reduz para capas-cache/
    tools/capas.py --baixar --enviar  baixa e copia para o console
    --sistemas GBA,SNES               só essas pastas do cartão
"""
import argparse
import difflib
import io
import json
import os
import re
import subprocess
import urllib.parse
import urllib.request
import xml.etree.ElementTree as ET

ADB = os.environ.get("ADB", "adb")
RAIZ = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
CACHE = os.path.join(RAIZ, "capas-cache")
ROMS = "/mnt/internal_sd/roms"
ALTURA = 300
UA = {"User-Agent": "m27-capas"}

# Pasta do cartão -> sistemas do libretro-thumbnails, na ordem de procura.
SISTEMAS = {
    "NES": ["Nintendo - Nintendo Entertainment System"],
    "FC": ["Nintendo - Nintendo Entertainment System", "Nintendo - Family Computer Disk System"],
    "NESH": ["Nintendo - Nintendo Entertainment System"],
    "SNES": ["Nintendo - Super Nintendo Entertainment System"],
    "SFC": ["Nintendo - Super Nintendo Entertainment System"],
    "GB": ["Nintendo - Game Boy", "Nintendo - Game Boy Color"],
    "GBC": ["Nintendo - Game Boy Color", "Nintendo - Game Boy"],
    "GBA": ["Nintendo - Game Boy Advance"],
    "GBAH": ["Nintendo - Game Boy Advance"],
    "N64": ["Nintendo - Nintendo 64"],
    "GAMEGEAR": ["Sega - Game Gear"],
    "MASTERSYSTEM": ["Sega - Master System - Mark III"],
    "MEGADRIVE": ["Sega - Mega Drive - Genesis"],
    "GENESIS": ["Sega - Mega Drive - Genesis"],
    "GENH": ["Sega - Mega Drive - Genesis"],
    "NGP": ["SNK - Neo Geo Pocket"],
    "NGPC": ["SNK - Neo Geo Pocket Color", "SNK - Neo Geo Pocket"],
    "PCENGINE": ["NEC - PC Engine - TurboGrafx 16", "NEC - PC Engine SuperGrafx"],
    "PCENGINECD": ["NEC - PC Engine CD - TurboGrafx-CD"],
    "WONDERSWAN": ["Bandai - WonderSwan"],
    "WONDERSWANCOLOR": ["Bandai - WonderSwan Color"],
    "ATARI2600": ["Atari - 2600"],
    "ATARI5200": ["Atari - 5200"],
    "ATARI7800": ["Atari - 7800"],
    "ATARILYNX": ["Atari - Lynx"],
    "PSX": ["Sony - PlayStation"],
    "PSP": ["Sony - PlayStation Portable"],
    "DREAMCAST": ["Sega - Dreamcast"],
    "ARCADE": ["FBNeo - Arcade Games", "SNK - Neo Geo"],
    "FBNEO": ["FBNeo - Arcade Games"],
    "CPS1": ["FBNeo - Arcade Games"],
    "CPS2": ["FBNeo - Arcade Games"],
    "CPS3": ["FBNeo - Arcade Games"],
    "MAME": ["MAME"],
}
ARCADE = {"ARCADE", "FBNEO", "CPS1", "CPS2", "CPS3", "MAME"}
FBNEO_DAT = ("https://raw.githubusercontent.com/libretro/FBNeo/master/dats/"
             "FinalBurn%20Neo%20(ClrMame%20Pro%20XML,%20Neogeo%20only).dat")
IGNORAR = {"db", "txt", "png", "jpg", "jpeg", "gif", "bmp", "xml", "json", "ini", "cfg", "cht", "srm", "sav",
           "state", "dat", "nfo", "pdf", "sh", "lpl", "log", "fs", "nv", "hi", "flash", "tcxs", "sub"}
BIOS = {"neogeo.zip", "pgm.zip"}


def get(url):
    return urllib.request.urlopen(urllib.request.Request(url, headers=UA), timeout=60).read()


def repo(sistema):
    return sistema.replace(" ", "_")


def jogos_do_cartao(so):
    out = subprocess.run([ADB, "shell", "cd %s && for d in */; do for f in \"$d\"*; do [ -f \"$f\" ] && echo \"./$f\"; done; done" % ROMS],
                         capture_output=True).stdout.decode("utf-8", "replace").replace("\r", "")
    arqs = [l[2:] for l in out.split("\n") if l.startswith("./")]
    todos = set(arqs)
    jogos = []
    for a in sorted(arqs):
        pasta, nome = a.split("/", 1)
        if so and pasta.upper() not in so:
            continue
        if nome.startswith(".") or nome.lower() in BIOS or "." not in nome:
            continue
        base, ext = nome.rsplit(".", 1)
        ext = ext.lower()
        if ext in IGNORAR or re.match(r"state\d+$", ext):
            continue
        if ext in ("bin", "img", "ccd") and "%s/%s.cue" % (pasta, base) in todos:
            continue
        jogos.append((pasta, nome, base))
    return jogos


_indices = {}


def indice(sistema):
    """Nomes (sem .png) das capas do sistema, pela API do GitHub (2 chamadas por sistema)."""
    if sistema not in _indices:
        nomes = []
        try:
            raiz = json.loads(get("https://api.github.com/repos/libretro-thumbnails/%s/git/trees/master" % repo(sistema)))
            sha = next(t["sha"] for t in raiz["tree"] if t["path"] == "Named_Boxarts")
            arvore = json.loads(get("https://api.github.com/repos/libretro-thumbnails/%s/git/trees/%s" % (repo(sistema), sha)))
            nomes = [t["path"][:-4] for t in arvore["tree"] if t["path"].lower().endswith(".png")]
        except Exception as e:
            print("  aviso: não li o índice de %s (%s)" % (sistema, e))
        _indices[sistema] = nomes
    return _indices[sistema]


_fbneo = None


def titulo_arcade(curto):
    global _fbneo
    if _fbneo is None:
        _fbneo = {}
        try:
            for g in ET.fromstring(get(FBNEO_DAT)).iter("game"):
                d = g.find("description")
                if d is not None and d.text:
                    _fbneo[g.get("name")] = d.text
        except Exception as e:
            print("  aviso: não li o DAT do FBNeo (%s)" % e)
    return _fbneo.get(curto.lower())


def libretro(nome):
    return re.sub(r'[&*/:`<>?\\|"]', "_", nome)


def sem_tags(n):
    return re.sub(r"\s*[\[(].*$", "", n).strip()


def norm(n):
    n = sem_tags(n).lower().replace("&", "and")
    n = re.sub(r"^the\s+|,\s*the$|\s+the$", "", n)
    return re.sub(r"[^a-z0-9]+", "", n)


REGIOES = ("(USA)", "(World)", "(USA, Europe)", "(Europe)", "(Japan, USA)", "(Japan)", "(Brazil)")


# Casos em que o nome do arquivo engana a busca (conferidos à mão).
FIXOS = {
    ("SFC", "Final Fantasy 4 (BR)"): ("Nintendo - Super Nintendo Entertainment System", "Final Fantasy II (USA)"),
    ("SFC", "Final Fantasy 6 (BR)"): ("Nintendo - Super Nintendo Entertainment System", "Final Fantasy III (USA)"),
    ("SNES", "Final Fantasy 6 (BR)"): ("Nintendo - Super Nintendo Entertainment System", "Final Fantasy III (USA)"),
    ("GAMEGEAR", "Streets of Rage II (World)"): ("Sega - Game Gear", "Streets of Rage 2 (World)"),
    ("MEGADRIVE", "Golden Axe I"): ("Sega - Mega Drive - Genesis", "Golden Axe (World) (Rev A)"),
    ("MEGADRIVE", "Rolling Thunder II"): ("Sega - Mega Drive - Genesis", "Rolling Thunder 2 (USA)"),
    ("MEGADRIVE", "Strider I"): ("Sega - Mega Drive - Genesis", "Strider (USA, Europe)"),
    ("NES", "Teenage Mutant Hero Turtles II"): ("Nintendo - Nintendo Entertainment System",
                                                "Teenage Mutant Ninja Turtles II - The Arcade Game (USA)"),
}

ROMANOS = {"i": "1", "ii": "2", "iii": "3", "iv": "4", "v": "5", "vi": "6", "vii": "7", "viii": "8", "ix": "9", "x": "10"}


def numeros(n):
    """Números do título (romanos viram arábicos), para não trocar Golden Axe por Golden Axe II."""
    ws = re.findall(r"[a-z0-9]+", sem_tags(n).lower())
    ns = (ROMANOS.get(w, w) for w in ws if w.isdigit() or (w in ROMANOS and (w not in ("i", "x") or ws.index(w) > 0)))
    return sorted(n for n in ns if n != "1")  # "Sonic I" = "Sonic"


def achar(pasta, base):
    """(sistema, nome no libretro) ou (None, None)."""
    base = re.sub(r"\.(z64|n64|v64|sfc|smc|gba|gb|gbc|nes|md|smd|chd|zip)$", "", base, flags=re.I)
    if (pasta.upper(), base) in FIXOS:
        return FIXOS[(pasta.upper(), base)]
    procurar = [base]
    if pasta.upper() in ARCADE:
        t = titulo_arcade(base)
        if t:
            procurar = [t]
    for sistema in SISTEMAS.get(pasta.upper(), []):
        idx = indice(sistema)
        if not idx:
            continue
        exato = set(idx)
        for p in procurar:
            if libretro(p) in exato:
                return sistema, libretro(p)
        por_norm = {}
        for n in idx:
            por_norm.setdefault(norm(n), []).append(n)
        for p in procurar:
            cands = por_norm.get(norm(p), [])
            # Versão final antes de beta/demo/protótipo.
            cands = sorted(cands, key=lambda c: (bool(re.search(r"\((Beta|Demo|Proto|Sample|Kiosk)", c)), len(c)))
            if cands:
                for reg in REGIOES:
                    for c in cands:
                        if reg in c:
                            return sistema, c
                return sistema, sorted(cands, key=len)[0]
        chaves = list(por_norm.keys())
        for p in procurar:
            perto = difflib.get_close_matches(norm(p), chaves, n=1, cutoff=0.88)
            if perto and numeros(por_norm[perto[0]][0]) != numeros(p):
                perto = None
            if perto:
                return sistema, sorted(por_norm[perto[0]], key=lambda c: (bool(re.search(r"\((Beta|Demo|Proto|Sample|Kiosk)", c)), len(c)))[0]
    return None, None


def reduzir(png):
    from PIL import Image, ImageFile
    ImageFile.LOAD_TRUNCATED_IMAGES = True
    im = Image.open(io.BytesIO(png)).convert("RGB")
    if im.height > ALTURA:
        im = im.resize((max(1, im.width * ALTURA // im.height), ALTURA), Image.LANCZOS)
    b = io.BytesIO()
    im.save(b, "JPEG", quality=85)
    return b.getvalue()


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--baixar", action="store_true", help="baixa de fato (sem isso só lista)")
    ap.add_argument("--enviar", action="store_true", help="copia para o console via adb")
    ap.add_argument("--sistemas", help="só estas pastas do cartão, separadas por vírgula")
    a = ap.parse_args()
    so = set(s.strip().upper() for s in a.sistemas.split(",")) if a.sistemas else None

    jogos = jogos_do_cartao(so)
    print("%d jogos no cartão" % len(jogos))
    if not a.baixar:
        for pasta, nome, base in jogos:
            print("  %s/%s" % (pasta, nome))
        print("\nUse --baixar para procurar e baixar as capas (thumbnails do libretro no GitHub).")
        return

    ok, sem, total_png, total_jpg = 0, [], 0, 0
    for pasta, nome, base in jogos:
        local = os.path.join(CACHE, pasta, ".capas", base + ".jpg")
        if os.path.exists(local):
            ok += 1
            continue
        sistema, achado = achar(pasta, base)
        if not achado:
            sem.append("%s/%s" % (pasta, nome))
            print("  sem capa: %s/%s" % (pasta, nome))
            continue
        url = "https://raw.githubusercontent.com/libretro-thumbnails/%s/master/Named_Boxarts/%s.png" % (
            repo(sistema), urllib.parse.quote(achado))
        try:
            png = get(url)
            # No GitHub, capas repetidas são links simbólicos: o "arquivo" é o nome do alvo.
            if not png.startswith(b"\x89PNG") and len(png) < 512:
                alvo = png.decode("utf-8", "replace").strip()
                png = get(url.rsplit("/", 1)[0] + "/" + urllib.parse.quote(alvo))
        except Exception as e:
            sem.append("%s/%s" % (pasta, nome))
            print("  falha baixando %s: %s" % (achado, e))
            continue
        try:
            jpg = reduzir(png)
        except Exception as e:
            sem.append("%s/%s" % (pasta, nome))
            print("  imagem inválida para %s: %s" % (achado, e))
            continue
        total_png += len(png)
        total_jpg += len(jpg)
        os.makedirs(os.path.dirname(local), exist_ok=True)
        with open(local, "wb") as f:
            f.write(jpg)
        ok += 1
        print("  ok: %s/%s%s" % (pasta, base, "" if achado == base else "   <- \"%s\"" % achado))

    os.makedirs(CACHE, exist_ok=True)
    with open(os.path.join(CACHE, "sem-capa.txt"), "w") as f:
        f.write("\n".join(sem) + "\n")
    print("\n%d com capa, %d sem capa (lista em %s/sem-capa.txt). Baixado agora: %.1f MB, reduzido: %.1f MB."
          % (ok, len(sem), CACHE, total_png / 1048576.0, total_jpg / 1048576.0))

    if a.enviar:
        for pasta in sorted(set(p for p, _, _ in jogos)):
            src = os.path.join(CACHE, pasta, ".capas")
            if not os.path.isdir(src):
                continue
            subprocess.run([ADB, "shell", "mkdir -p '%s/%s/.capas'" % (ROMS, pasta)], capture_output=True)
            r = subprocess.run([ADB, "push", src + "/.", "%s/%s/.capas/" % (ROMS, pasta)], capture_output=True)
            print("  %s: %s" % (pasta, "copiado" if r.returncode == 0 else r.stderr.decode().strip()))
        subprocess.run([ADB, "shell", "chmod -R 777 %s/*/.capas; sync" % ROMS], capture_output=True)
        print("Copiadas para o console. No launcher: START > Atualizar jogos.")


if __name__ == "__main__":
    main()
