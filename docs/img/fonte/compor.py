#!/usr/bin/env python3
"""Monta as imagens do README: foto do console (PNG da pessoa) + capturas na tela.
Uso: compor.py moldura.png saida_dir captura1.png [captura2.png ...]
Cada captura pode ser 1024x600 crua ou já a tela recortada; é ajustada sem esticar."""
import sys, os
import numpy as np
from PIL import Image, ImageDraw, ImageFont
from collections import deque

# tela preta da moldura (medida no PNG 1810x869)
SX0, SY0, SX1, SY1 = 319, 91, 1490, 784

def fundo_transparente(img):
    a = np.array(img.convert('RGB'))
    h, w, _ = a.shape
    claro = a.min(axis=2) > 225
    bg = np.zeros((h, w), bool)
    q = deque()
    for x in range(w):
        for y in (0, h - 1):
            if claro[y, x] and not bg[y, x]: bg[y, x] = True; q.append((y, x))
    for y in range(h):
        for x in (0, w - 1):
            if claro[y, x] and not bg[y, x]: bg[y, x] = True; q.append((y, x))
    while q:
        y, x = q.popleft()
        for dy, dx in ((1,0),(-1,0),(0,1),(0,-1)):
            ny, nx = y+dy, x+dx
            if 0 <= ny < h and 0 <= nx < w and claro[ny, nx] and not bg[ny, nx]:
                bg[ny, nx] = True; q.append((ny, nx))
    alpha = np.where(bg, 0, 255).astype(np.uint8)
    # borda suave: pixels vizinhos ao fundo ganham alfa pela claridade
    viz = np.zeros_like(bg)
    viz[1:] |= bg[:-1]; viz[:-1] |= bg[1:]; viz[:, 1:] |= bg[:, :-1]; viz[:, :-1] |= bg[:, 1:]
    anel = viz & ~bg
    lum = a.mean(axis=2)
    alpha[anel] = np.clip((255 - lum[anel]) * 255 / (255 - 70), 0, 255).astype(np.uint8)
    rgba = np.dstack([a, alpha])
    # desfaz o branco misturado na borda
    m = anel & (alpha > 0)
    f = alpha[m].astype(float) / 255
    for c in range(3):
        v = a[..., c][m].astype(float)
        rgba[..., c][m] = np.clip((v - 255 * (1 - f)) / np.maximum(f, 1e-3), 0, 255).astype(np.uint8)
    return Image.fromarray(rgba, 'RGBA')

def rotulos(img):
    """Troca os ícones genéricos sob os botões pequenos pelos nomes reais."""
    a = np.array(img)
    for x0, x1 in ((128, 224), (1588, 1685)):
        # cobre o ícone com a textura do corpo logo abaixo, com bordas suaves
        rem = a[744:772, x0-8:x1+8].astype(float)
        org = a[710:738, x0-8:x1+8].astype(float)
        n = x1 - x0 + 16
        w = np.clip(np.minimum(np.arange(n), np.arange(n)[::-1]) / 8.0, 0, 1)
        h = np.clip(np.minimum(np.arange(28), np.arange(28)[::-1]) / 3.0, 0, 1)
        m = (h[:, None] * w[None, :])[..., None]
        a[710:738, x0-8:x1+8] = (rem * m + org * (1 - m)).astype(np.uint8)
    img = Image.fromarray(a, 'RGBA')
    d = ImageDraw.Draw(img)
    try: fnt = ImageFont.truetype('DejaVuSans-Bold.ttf', 13)
    except OSError: fnt = ImageFont.truetype('/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf', 13)
    for cx, txt in ((145, 'V−'), (205, 'V+'), (1606, 'SELECT'), (1666, 'START')):
        d.text((cx, 724), txt, font=fnt, fill=(150, 151, 160, 255), anchor='mm')
    return img

def recorte_tela(cap):
    """Aceita a captura crua (1024x600) ou uma imagem já com moldura antiga (2380x1080)."""
    if cap.size == (2380, 1080):
        cap = cap.crop((420, 93, 1944, 986))
    return cap.convert('RGB')

def main():
    moldura, saida, caps = sys.argv[1], sys.argv[2], sys.argv[3:]
    os.makedirs(saida, exist_ok=True)
    base = rotulos(fundo_transparente(Image.open(moldura)))
    sw, sh = SX1 - SX0, SY1 - SY0
    for c in caps:
        tela = recorte_tela(Image.open(c))
        k = min(sw / tela.width, sh / tela.height)
        tw, th = round(tela.width * k), round(tela.height * k)
        tela = tela.resize((tw, th), Image.LANCZOS)
        out = base.copy()
        out.paste(tela, (SX0 + (sw - tw) // 2, SY0 + (sh - th) // 2))
        out = out.crop(out.getbbox())
        nome = os.path.join(saida, os.path.basename(c))
        out.save(nome)
        print(nome, out.size)
    base.crop(base.getbbox()).save(os.path.join(saida, 'moldura-transparente.png'))

if __name__ == '__main__':
    main()
