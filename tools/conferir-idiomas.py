#!/usr/bin/env python3
"""Confere as traduções do launcher (L.java): textos usados sem tradução, traduções sobrando,
%s/%d diferentes entre os idiomas e textos fixos que ficaram fora do L.t/L.f.
Uso: tools/conferir-idiomas.py   (sai com 1 se houver problema)"""
import pathlib
import re
import sys

SRC = pathlib.Path(__file__).resolve().parent.parent / "app/src/main/java/br/m27/launcher"
LIT = r'"((?:[^"\\]|\\.)*)"'
# Listas traduzidas na hora de desenhar.
LISTAS = {"LauncherView.java": ["TABS", "GROUP_NAMES", "ORDENS", "KB_ACTIONS", "CONTROLES_JOGO_ATALHOS", "CONTROLES_JOGO", "CONTROLES_RESTO"],
          "Theme.java": ["NOMES"]}
# Iguais em qualquer idioma: nomes próprios, marcas e botões.
IGUAIS = {"#", "NEON//M27", "LUME", "ORBE", "Save / Load", "X", "Y", "SELECT", "START", "R2", "L2", "A / B", "L1 / R1",
          "SELECT + START", "SELECT + R2", "SELECT + L2", "SELECT + X"}


def norm(s):
    return s.replace("\\u201c", "“").replace("\\u201d", "”").replace("\\u203a", "›")


tabela, erros = {}, []
lang = (SRC / "L.java").read_text(encoding="utf-8")
corpo = lang[lang.index("TEXTOS = {"):]
for m in re.finditer(r"\{\s*" + LIT + r"\s*,\s*" + LIT + r"\s*,\s*" + LIT + r"\s*\}", corpo):
    pt, en, es = m.groups()
    if pt in tabela:
        erros.append(f"repetido na tabela: {pt}")
    tabela[pt] = (en, es)
    if len({tuple(re.findall(r"%[sd]", x)) for x in (pt, en, es)}) != 1:
        erros.append(f"%s/%d diferentes: {pt}")

usados = set(re.findall(r'\b[tf]\(' + LIT, lang))
for f in sorted(SRC.glob("*.java")):
    if f.name == "L.java":
        continue
    s = f.read_text(encoding="utf-8")
    for nome in LISTAS.get(f.name, []):
        ini = re.search(r"\b" + nome + r" = \{", s).end()
        fim = s.index("};", ini)
        usados |= {norm(x) for x in re.findall(LIT, s[ini:fim])} - IGUAIS
        s = s[:ini] + s[fim:]
    if f.name == "LauncherView.java":
        usados |= set(re.findall(r'hints\.add\(new String\[\]\{"[^"]*", ' + LIT, s))
        usados |= {x for par in re.findall(r'hints\.add\(new String\[\]\{"[^"]*", \w+ \? ' + LIT + " : " + LIT, s) for x in par}
        s = re.sub(r"hints\.add\(.*", "", s)
    for m in re.finditer(r"\bL\.t\(([^\"()]*)" + LIT + "(?: : " + LIT + ")?", s):
        usados |= {x for x in m.groups()[1:] if x}
    usados |= set(re.findall(r"\bL\.f\(" + LIT, s))
    for n, linha in enumerate(s.split("\n"), 1):
        if linha.strip().startswith(("/*", "*", "//")) or f.name == "Diagnostics.java" and "out.add" in linha:
            continue   # comentários e o relatório de diagnóstico, que é só em português
        limpa = re.sub(r"\bL\.[tf]\([^\"()]*" + LIT + "(?: : " + LIT + ")?", "", re.sub(r"/\*\*.*?\*/| // .*", "", linha))
        for x in re.findall(LIT, limpa):
            if x in tabela and x not in ("OK", "Menu"):
                erros.append(f"{f.name}:{n}: texto fixo sem L.t: {x}")
        if re.search(r'(toast|fail|drawText)\(\s*"[^"]*[a-zà-ú]{3}', limpa):
            erros.append(f"{f.name}:{n}: texto fixo: {linha.strip()}")

erros += [f"sem tradução: {x}" for x in sorted(usados - set(tabela))]
erros += [f"tradução sem uso: {x}" for x in sorted(set(tabela) - usados)]
print("\n".join(erros) if erros else f"OK: {len(tabela)} textos em português, inglês e espanhol.")
sys.exit(bool(erros))
