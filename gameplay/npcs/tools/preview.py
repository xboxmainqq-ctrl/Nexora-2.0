"""Generate a lineup diagram of actual skin atlas faces, rather than a game screenshot."""
from pathlib import Path
from PIL import Image,ImageDraw,ImageFont
import sys
src,out=Path(sys.argv[1]),Path(sys.argv[2])
rows=[line.split('\t') for line in (src/'manifest.tsv').read_text().splitlines()]
W,H=1640,200+((len(rows)+6)//7)*310
im=Image.new('RGB',(W,H),(16,19,32));d=ImageDraw.Draw(im)
normal='/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf';bold='/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf'
def f(s,b=False):return ImageFont.truetype(bold if b else normal,s)
d.text((50,39),f"NEXORA   /   {len(rows)} NPC",font=f(48,True),fill=(219,185,253))
d.text((51,100),"Оригинальные скины плагина · вид спереди из точных текстур · не скриншот игры",font=f(21),fill=(178,196,219))
for i,(id,title,action) in enumerate(rows):
    x=40+(i%7)*224;y=165+(i//7)*310
    d.rounded_rectangle((x,y,x+211,y+292),radius=15,fill=(27,33,49),outline=(78,63,102),width=2)
    a=Image.frombytes('RGBA',(64,64),(src/(id+'.rgba')).read_bytes())
    model=Image.new('RGBA',(16,32))
    for uv,dst in [((8,8,16,16),(4,0)),((20,20,28,32),(4,8)),((44,20,48,32),(0,8)),((36,52,40,64),(12,8)),((4,20,8,32),(4,20)),((20,52,24,64),(8,20))]:
        model.paste(a.crop(uv),dst)
    model=model.resize((96,192),Image.Resampling.NEAREST)
    im.paste(model,(x+58,y+15),model)
    # Fit Russian NPC titles without clipping.
    size=18
    while d.textlength(title,font=f(size,True))>192 and size>11:size-=1
    d.text((x+105,y+228),title,font=f(size,True),fill=(223,230,245),anchor='mm')
    d.text((x+105,y+256),action,font=f(17),fill=(109,212,227),anchor='mm')
d.text((45,H-35),"NPC появляются в уже готовой цитадели: без перестройки мира, без изменения базы игроков.",font=f(18),fill=(151,164,188))
im.save(out,optimize=True)
