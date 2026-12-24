#!/usr/bin/env python3
"""capa4.py a.png b.png c.png d.png saida.png — grade 2x2, fundo transparente."""
import sys
from PIL import Image
ims=[Image.open(f).convert('RGBA') for f in sys.argv[1:5]]
W,gap=2360,40; pw=(W-gap)//2
ims=[i.resize((pw,round(i.height*pw/i.width)),Image.LANCZOS) for i in ims]
h=ims[0].height
out=Image.new('RGBA',(W,2*h+gap),(0,0,0,0))
for k,i in enumerate(ims): out.alpha_composite(i,((k%2)*(pw+gap),(k//2)*(h+gap)))
out.save(sys.argv[5]); print(sys.argv[5],out.size)
