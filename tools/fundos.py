#!/usr/bin/env python3
"""Fundos (arte de fundo) e logos dos jogos do cartão do M27, para a tela Início.

De onde vêm: LaunchBox Games Database (https://gamesdb.launchbox-app.com), base aberta mantida pela
comunidade do LaunchBox. O arquivo público Metadata.zip traz a lista de jogos e de imagens de cada
um; as imagens ficam em https://images.launchbox-app.com/<arquivo>. Não precisa de conta nem de chave.
As imagens são enviadas por fãs e pertencem aos donos dos jogos; são usadas só para exibição pessoal
no console (veja tools/FUNDOS-ORIGEM.md).

O que pega, por jogo:
  fundo: "Fanart - Background"; se não houver, "Screenshot - Gameplay". Corte central em 1024x600,
         JPEG 80%  ->  roms/<PASTA>/.fundos/<nome da rom sem extensão>.jpg
  logo:  "Clear Logo", PNG com transparência, até 500 px de largura
         ->  roms/<PASTA>/.logos/<nome da rom sem extensão>.png
Ficam também em fundos-cache/ no repositório (não baixa de novo o que já tem).

Uso:
    tools/fundos.py --levantar          quantos jogos têm fundo e logo (não baixa imagens)
    tools/fundos.py --baixar            baixa e reduz para fundos-cache/
    tools/fundos.py --enviar            copia o cache para o console pelo ADB
    --sistemas GBA,SNES                 só essas pastas do cartão
"""
import argparse
import concurrent.futures
import difflib
import io
import os
import re
import subprocess
import sys
import urllib.request
import xml.etree.ElementTree as ET
import zipfile

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import capas  # noqa: E402  (lista de jogos do cartão e nomes de arcade)

ADB = capas.ADB
RAIZ = capas.RAIZ
CACHE = os.path.join(RAIZ, "fundos-cache")
LB = os.path.join(CACHE, "lb")
META_URL = "https://gamesdb.launchbox-app.com/Metadata.zip"
IMG_URL = "https://images.launchbox-app.com/"
ROMS = capas.ROMS
UA = {"User-Agent": "m27-fundos"}
LARG, ALT = 1024, 600
LOGO_MAX = 500

PLATAFORMAS = {
    "NES": ["Nintendo Entertainment System"],
    "NESH": ["Nintendo Entertainment System"],
    "FC": ["Nintendo Entertainment System", "Nintendo Famicom Disk System"],
    "SNES": ["Super Nintendo Entertainment System"],
    "SFC": ["Super Nintendo Entertainment System"],
    "GB": ["Nintendo Game Boy", "Nintendo Game Boy Color"],
    "GBC": ["Nintendo Game Boy Color", "Nintendo Game Boy"],
    "GBA": ["Nintendo Game Boy Advance"],
    "GBAH": ["Nintendo Game Boy Advance"],
    "N64": ["Nintendo 64"],
    "GAMEGEAR": ["Sega Game Gear"],
    "MASTERSYSTEM": ["Sega Master System"],
    "MEGADRIVE": ["Sega Genesis"],
    "GENESIS": ["Sega Genesis"],
    "GENH": ["Sega Genesis"],
    "NGP": ["SNK Neo Geo Pocket", "SNK Neo Geo Pocket Color"],
    "NGPC": ["SNK Neo Geo Pocket Color", "SNK Neo Geo Pocket"],
    "PCENGINE": ["NEC TurboGrafx-16"],
    "PCENGINECD": ["NEC TurboGrafx-CD"],
    "WONDERSWAN": ["WonderSwan"],
    "WONDERSWANCOLOR": ["WonderSwan Color", "WonderSwan"],
    "ATARI2600": ["Atari 2600"],
    "ATARI5200": ["Atari 5200"],
    "ATARI7800": ["Atari 7800"],
    "ATARILYNX": ["Atari Lynx"],
    "PSX": ["Sony Playstation"],
    "PSP": ["Sony PSP"],
    "DREAMCAST": ["Sega Dreamcast"],
    "DOS": ["MS-DOS"],
    "ARCADE": ["Arcade", "SNK Neo Geo AES", "SNK Neo Geo MVS"],
    "FBNEO": ["Arcade", "SNK Neo Geo AES", "SNK Neo Geo MVS"],
    "CPS1": ["Arcade"],
    "CPS2": ["Arcade"],
    "CPS3": ["Arcade"],
    "MAME": ["Arcade", "SNK Neo Geo AES", "SNK Neo Geo MVS"],
}
TIPOS = ("Fanart - Background", "Screenshot - Gameplay", "Clear Logo")
# Região preferida da imagem (menor = melhor).
REGIAO = {None: 0, "North America": 1, "World": 1, "United States": 1, "Europe": 2, "Brazil": 2}


# Nome exato no LaunchBox para arquivos cujo nome engana a busca (conferidos à mão).
FIXOS = {
    ("GAMEGEAR", "Shining Force II - The Sword of Hajya (USA)"): "Shining Force: The Sword of Hajya",
    ("GBA", "Breath of Fire II Português (BR)"): "Breath of Fire II",
    ("MASTERSYSTEM", "The Lucky Dime Cape"): "The Lucky Dime Caper starring Donald Duck",
    ("MASTERSYSTEM", "Montezuma's Revenge"): "Montezuma's Revenge Featuring Panama Joe",
    ("MEGADRIVE", "ECCO I - ECCO the Dolphin"): "Ecco the Dolphin",
    ("MEGADRIVE", "World of Illusion (World) (Pirate)"): "World of Illusion Starring Mickey Mouse and Donald Duck",
    ("NGPC", "Fatal Fury F-Contact (NA)"): "Fatal Fury: First Contact: Pocket Fighting Series",
    ("SFC", "Dragon_quest_I_e_II"): "Dragon Quest I・II",
    ("SNES", "Dragon Quest I & II"): "Dragon Quest I・II",
}


def get(url):
    return urllib.request.urlopen(urllib.request.Request(url, headers=UA), timeout=60).read()


def metadata():
    """Lê o Metadata.zip (baixa se não tiver): jogos das plataformas usadas, nomes e imagens."""
    z = os.path.join(LB, "Metadata.zip")
    if not os.path.exists(z):
        os.makedirs(LB, exist_ok=True)
        print("baixando %s ..." % META_URL)
        with open(z + ".part", "wb") as f:
            f.write(get(META_URL))
        os.rename(z + ".part", z)
    usadas = set(p for ps in PLATAFORMAS.values() for p in ps)
    jogos = {}      # id -> (nome, plataforma)
    nomes = {}      # id -> [nomes alternativos]
    imagens = {}    # id -> {tipo: [(região, arquivo)]}
    with zipfile.ZipFile(z) as zf:
        with zf.open("Metadata.xml") as f:
            for _, el in ET.iterparse(f):
                t = el.tag
                if t == "Game":
                    p = el.findtext("Platform")
                    if p in usadas:
                        jogos[el.findtext("DatabaseID")] = (el.findtext("Name") or "", p)
                    el.clear()
                elif t == "GameAlternateName":
                    nomes.setdefault(el.findtext("DatabaseID"), []).append(el.findtext("AlternateName") or "")
                    el.clear()
                elif t == "GameImage":
                    tipo = el.findtext("Type")
                    if tipo in TIPOS:
                        imagens.setdefault(el.findtext("DatabaseID"), {}).setdefault(tipo, []).append(
                            (el.findtext("Region"), el.findtext("FileName")))
                    el.clear()
        mame = {}
        with zf.open("Mame.xml") as f:
            for _, el in ET.iterparse(f):
                if el.tag == "MameFile":
                    mame[(el.findtext("FileName") or "").lower()] = el.findtext("Name") or ""
                    el.clear()
    return jogos, nomes, imagens, mame


def chaves(nome):
    """Formas normalizadas de um título (inteiro, antes de ' / ', antes do subtítulo)."""
    out = []
    for parte in [nome] + nome.split(" / ")[:1]:
        n = capas.norm(parte.replace(":", " -"))
        if n:
            out.append(n)
    return out


class Indice:
    def __init__(self, jogos, nomes, imagens):
        self.imagens = imagens
        self.por = {}   # plataforma -> {chave: [id]}  (nome inteiro)
        self.parte = {}  # plataforma -> {chave: [id]}  (só o começo do nome: antes de " / " ou de ":")
        self.alt = {}    # plataforma -> {chave: [id]}  (nomes alternativos)
        self.exato = {}  # (plataforma, nome) -> id
        for gid, (nome, plat) in jogos.items():
            self.exato.setdefault((plat, nome), gid)
            d = self.por.setdefault(plat, {})
            e = self.parte.setdefault(plat, {})
            a = self.alt.setdefault(plat, {})
            for i, n in enumerate([nome] + nomes.get(gid, [])):
                ks = chaves(n)
                if ks:
                    (d if i == 0 else a).setdefault(ks[0], []).append(gid)
                for k in ks[1:]:
                    e.setdefault(k, []).append(gid)
                k = capas.norm(re.split(r":| - ", n)[0])
                if k:
                    e.setdefault(k, []).append(gid)
        self.nome = {gid: n for gid, (n, _) in jogos.items()}

    def melhor(self, ids):
        # O registro com mais imagens úteis.
        return max(set(ids), key=lambda g: (bool(self.imagens.get(g, {}).get("Fanart - Background")),
                                            bool(self.imagens.get(g, {}).get("Clear Logo")),
                                            sum(len(v) for v in self.imagens.get(g, {}).values())))

    def achar(self, pasta, titulos, fixo=None):
        if fixo:
            for plat in PLATAFORMAS.get(pasta, []):
                if (plat, fixo) in self.exato:
                    return self.exato[(plat, fixo)]
        for tabela in (self.por, self.alt, self.parte):
            for plat in PLATAFORMAS.get(pasta, []):
                d = tabela.get(plat, {})
                for t in titulos:
                    for k in chaves(t):
                        if k in d:
                            return self.melhor(d[k])
        for plat in PLATAFORMAS.get(pasta, []):
            d = dict(self.alt.get(plat, {}))
            d.update(self.por.get(plat, {}))
            for t in titulos:
                k = capas.norm(t)
                perto = difflib.get_close_matches(k, d.keys(), n=1, cutoff=0.88) if k else []
                if perto:
                    gid = self.melhor(d[perto[0]])
                    if capas.numeros(self.nome[gid]) == capas.numeros(t):
                        return gid
        return None


def escolher(lista):
    if not lista:
        return None
    return sorted(lista, key=lambda r: (REGIAO.get(r[0], 3), r[1]))[0][1]


def titulos_de(pasta, base, mame):
    base = re.sub(r"\.(z64|n64|v64|sfc|smc|gba|gb|gbc|nes|md|smd|chd|zip)$", "", base, flags=re.I)
    if (pasta, base) in capas.FIXOS:
        return [capas.FIXOS[(pasta, base)][1], base]
    if pasta in capas.ARCADE or pasta == "MAME":
        t = mame.get(base.lower()) or capas.titulo_arcade(base)
        if t:
            return [t, base]
    return [base]


def planejar(so):
    jogos, nomes, imagens, mame = metadata()
    idx = Indice(jogos, nomes, imagens)
    plano = []
    vistos = set()
    for pasta, nome, base in capas.jogos_do_cartao(so):
        # Saves (.state.auto) não são jogos; e o mesmo jogo em dois arquivos só conta uma vez.
        if re.search(r"\.state\d*$", base) or (pasta, base) in vistos:
            continue
        vistos.add((pasta, base))
        gid = idx.achar(pasta.upper(), titulos_de(pasta.upper(), base, mame), FIXOS.get((pasta.upper(), base)))
        im = imagens.get(gid, {}) if gid else {}
        fundo = escolher(im.get("Fanart - Background"))
        tipo = "fanart" if fundo else None
        if not fundo:
            fundo = escolher(im.get("Screenshot - Gameplay"))
            tipo = "tela" if fundo else None
        logo = escolher(im.get("Clear Logo"))
        plano.append(dict(pasta=pasta, nome=nome, base=base, gid=gid, lb=idx.nome.get(gid),
                          fundo=fundo, tipo=tipo, logo=logo))
    return plano


def reduzir_fundo(dados):
    from PIL import Image, ImageFile
    ImageFile.LOAD_TRUNCATED_IMAGES = True
    im = Image.open(io.BytesIO(dados)).convert("RGB")
    esc = max(LARG / im.width, ALT / im.height)
    w, h = max(LARG, round(im.width * esc)), max(ALT, round(im.height * esc))
    # Telas de jogo pequenas ficam serrilhadas ampliadas com LANCZOS; NEAREST guarda os pixels.
    filtro = Image.NEAREST if im.width < LARG / 2 else Image.LANCZOS
    im = im.resize((w, h), filtro)
    x, y = (w - LARG) // 2, (h - ALT) // 2
    im = im.crop((x, y, x + LARG, y + ALT))
    b = io.BytesIO()
    im.save(b, "JPEG", quality=80, optimize=True)
    return b.getvalue()


def reduzir_logo(dados):
    from PIL import Image, ImageFile
    ImageFile.LOAD_TRUNCATED_IMAGES = True
    im = Image.open(io.BytesIO(dados)).convert("RGBA")
    caixa = im.getbbox()
    if caixa:
        im = im.crop(caixa)
    if im.width > LOGO_MAX:
        im = im.resize((LOGO_MAX, max(1, im.height * LOGO_MAX // im.width)), Image.LANCZOS)
    if im.height > 220:
        im = im.resize((max(1, im.width * 220 // im.height), 220), Image.LANCZOS)
    b = io.BytesIO()
    im.save(b, "PNG", optimize=True)
    return b.getvalue()


def baixar(p):
    feito = []
    for chave, pasta_dest, ext, red in (("fundo", ".fundos", ".jpg", reduzir_fundo),
                                         ("logo", ".logos", ".png", reduzir_logo)):
        arq = p[chave]
        if not arq:
            continue
        local = os.path.join(CACHE, p["pasta"], pasta_dest, p["base"] + ext)
        if os.path.exists(local):
            feito.append((chave, 0, os.path.getsize(local)))
            continue
        try:
            dados = get(IMG_URL + arq)
            out = red(dados)
        except Exception as e:
            print("  falha %s %s/%s: %s" % (chave, p["pasta"], p["base"], e))
            continue
        os.makedirs(os.path.dirname(local), exist_ok=True)
        with open(local, "wb") as f:
            f.write(out)
        feito.append((chave, len(dados), len(out)))
    return feito


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--levantar", action="store_true", help="só conta o que existe (não baixa imagens)")
    ap.add_argument("--baixar", action="store_true", help="baixa e reduz para fundos-cache/")
    ap.add_argument("--enviar", action="store_true", help="copia o cache para o console via adb")
    ap.add_argument("--sistemas", help="só estas pastas do cartão, separadas por vírgula")
    a = ap.parse_args()
    so = set(s.strip().upper() for s in a.sistemas.split(",")) if a.sistemas else None
    if not (a.levantar or a.baixar or a.enviar):
        ap.print_help()
        return

    if a.levantar or a.baixar:
        plano = planejar(so)
        n = len(plano)
        fan = sum(1 for p in plano if p["tipo"] == "fanart")
        tela = sum(1 for p in plano if p["tipo"] == "tela")
        logo = sum(1 for p in plano if p["logo"])
        nada = [p for p in plano if not p["fundo"] and not p["logo"]]
        sem_reg = [p for p in plano if not p["gid"]]
        por = {}
        for p in plano:
            c = por.setdefault(p["pasta"], [0, 0, 0, 0])
            c[0] += 1
            c[1] += p["tipo"] == "fanart"
            c[2] += p["tipo"] == "tela"
            c[3] += bool(p["logo"])
        print("%d jogos; achados no LaunchBox: %d" % (n, n - len(sem_reg)))
        print("fundo: %d fanart + %d tela de jogo = %d; logo: %d; nada: %d" % (fan, tela, fan + tela, logo, len(nada)))
        print("%-16s %5s %7s %5s %5s" % ("pasta", "jogos", "fanart", "tela", "logo"))
        for k in sorted(por):
            print("%-16s %5d %7d %5d %5d" % ((k,) + tuple(por[k])))
        with open(os.path.join(CACHE, "levantamento.txt"), "w") as f:
            for p in plano:
                f.write("%s/%s\t%s\t%s\t%s\n" % (p["pasta"], p["base"], p["lb"] or "-", p["tipo"] or "-",
                                                  "logo" if p["logo"] else "-"))
        print("estimativa no cartão: ~%.0f MB (fundo ~110 KB, logo ~40 KB)"
              % (((fan + tela) * 110 + logo * 40) / 1024.0))
        print("lista em %s/levantamento.txt" % CACHE)

    if a.baixar:
        baixado = reduzido = 0
        with concurrent.futures.ThreadPoolExecutor(6) as ex:
            for feito in ex.map(baixar, plano):
                for _, b, r in feito:
                    baixado += b
                    reduzido += r
        print("baixado agora: %.1f MB; no cache (reduzido): %.1f MB" % (baixado / 1048576.0, reduzido / 1048576.0))

    if a.enviar:
        for pasta in sorted(os.listdir(CACHE)):
            for sub in (".fundos", ".logos"):
                src = os.path.join(CACHE, pasta, sub)
                if not os.path.isdir(src) or (so and pasta not in so):
                    continue
                subprocess.run([ADB, "shell", "mkdir -p '%s/%s/%s'" % (ROMS, pasta, sub)], capture_output=True)
                r = subprocess.run([ADB, "push", src + "/.", "%s/%s/%s/" % (ROMS, pasta, sub)], capture_output=True)
                print("  %s/%s: %s" % (pasta, sub, "copiado" if r.returncode == 0 else r.stderr.decode().strip()))
        subprocess.run([ADB, "shell", "chmod -R 777 %s/*/.fundos %s/*/.logos; sync" % (ROMS, ROMS)],
                       capture_output=True)
        print("Copiados para o console.")


if __name__ == "__main__":
    main()
