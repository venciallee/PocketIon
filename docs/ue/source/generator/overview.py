"""One picture of every state: python3 overview.py <docs/ue> <out.png>. Families from section 10 of the canvas."""
import json,sys,glob
from pathlib import Path
from PIL import Image,ImageDraw,ImageFont
R=Path(sys.argv[1]); c=json.load(open(R/'source/canvas.json')); E='.dc.html'
import subprocess
F=subprocess.run(['fc-match','-f','%{file}','Noto Sans CJK SC:bold'],capture_output=True,text=True).stdout
f1=ImageFont.truetype(F,34); f2=ImageFont.truetype(F,18)
y0=c['notes']['v2f10']['y']+320
fam=sorted([(n['x'],n['text'],n['maxW']+80) for k,n in c['notes'].items() if k.startswith('v2s')])
B={k:v for k,v in c['boards'].items() if v.get('page')=='v2' and v['y']>=y0}
H,G,W=420,18,3600; blocks=[]
for x,t,w in fam:
    items=[(round((v['x']-x)/492),v['y'],k) for k,v in B.items() if x<=v['x']<x+w]
    ys=[y0,y0+974,y0+1948,y0+2963]; cols=max(i[0] for i in items)+1; cw=round(H*412/915)+G
    im=Image.new('RGB',(cols*cw+G,56+4*(H+G)+36),(22,23,25)); d=ImageDraw.Draw(im); d.text((G,8),t,font=f1,fill=(244,245,246))
    for col,y,k in items:
        p=R/('ios' if '-ios-' in k else 'android')/k.replace(E,'.png'); a=Image.open(p).convert('RGBA').convert('RGB'); a=a.resize((round(a.width*H/a.height),H),Image.LANCZOS); r=ys.index(y); im.paste(a,(G+col*cw,56+r*(H+G)))
        if r==0 or not any(i[0]==col and i[1]<y for i in items):
            s=B[k]['title'].split('：')[-1].split(' · ')[-1]; d.text((G+col*cw,56+4*(H+G)+4),s[:10],font=f2,fill=(139,141,147))
    blocks.append(im)
rows=[[]]
for b in blocks:
    if sum(i.width for i in rows[-1])+b.width>W and rows[-1]: rows.append([])
    rows[-1].append(b)
S=Image.new('RGB',(max(sum(i.width for i in r) for r in rows),sum(max(i.height for i in r) for r in rows)),(22,23,25)); y=0
for r in rows:
    x=0
    for i in r: S.paste(i,(x,y)); x+=i.width
    y+=max(i.height for i in r)
import io,imagequant,oxipng
b=io.BytesIO(); imagequant.quantize_pil_image(S.convert('RGBA'),dithering_level=1.0,max_colors=256).save(b,'PNG'); Path(sys.argv[2]).write_bytes(oxipng.optimize_from_memory(b.getvalue(),level=2)); print(S.size)
