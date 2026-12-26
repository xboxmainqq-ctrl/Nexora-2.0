"""Render exact additive overlay geometry (approximate block colors), not a game screenshot."""
import struct,sys
import numpy as np
from PIL import Image,ImageDraw,ImageFont
src,out=sys.argv[1:3]
raw=open(src,'rb').read();r,lo,hi,added,groups=struct.unpack('>iiiii',raw[:20])
a=np.frombuffer(raw[20:],dtype='>u2').reshape((2*r+1,2*r+1,hi-lo+1))
colors={2:(75,142,78),38:(212,105,154),41:(229,178,53),49:(49,35,69),57:(60,208,198),63:(150,117,75),98:(132,135,147),155:(222,221,209),168:(71,144,131),169:(177,246,236),201:(165,124,189),241:(124,76,190),528:(45,45,56),529:(60,56,71),532:(57,54,67),534:(62,51,75),559:(223,222,215),582:(154,94,216),593:(122,161,91),642:(68,67,81),791:(112,69,75),803:(223,148,181)}
def rgb(v,x,z,y,pct):
    id,meta=v>>4,v&15
    c=colors.get(id,(143,135,156))
    if id in (35,171):c=(232,191,62) if meta==4 else (133,74,191)
    if id==241:c=(79,209,221) if meta==9 else (147,87,212)
    j=((x*43+z*13+y*71)%9)-4
    return tuple(int(np.clip(int(t*pct)+j,0,255)) for t in c)
def get(x,z,y):return int(a[x,z,y]) if 0<=x<a.shape[0] and 0<=z<a.shape[1] and 0<=y<a.shape[2] else 0
W,H=1760,1200
im=Image.new('RGB',(W,H),(15,19,32));d=ImageDraw.Draw(im)
for y in range(H):
 f=y/H;d.line((0,y,W,y),fill=(int(13+14*f),int(18+10*f),int(36+13*f)))
def project(x,z,y):
 x-=r;z-=r;y+=lo
 return 650+(x-z)*5.5, 635+(x+z)*2.65-(y-70)*5.5
coords=np.argwhere(a!=0).tolist();coords.sort(key=lambda t:(sum(t),t[2],t[0],t[1]))
for x,z,y in coords:
 v=get(x,z,y);id=v>>4
 # Carpet is thin; flowers are rendered as small petals instead of blocking the walkway.
 height=.08 if id==171 else .65 if id==38 else 1
 if id==38:
    cx,cz=x+.5,z+.5
    d.line([project(cx,cz,y),project(cx,cz,y+.5)],fill=(62,125,66),width=2)
    d.polygon([project(cx-.28,cz-.28,y+.5),project(cx+.28,cz-.28,y+.5),project(cx+.28,cz+.28,y+.5),project(cx-.28,cz+.28,y+.5)],fill=rgb(v,x,z,y,1.1))
    continue
 if not get(x+1,z,y) or id==171:d.polygon([project(x+1,z,y),project(x+1,z+1,y),project(x+1,z+1,y+height),project(x+1,z,y+height)],fill=rgb(v,x,z,y,.68))
 if not get(x,z+1,y) or id==171:d.polygon([project(x,z+1,y),project(x+1,z+1,y),project(x+1,z+1,y+height),project(x,z+1,y+height)],fill=rgb(v,x,z,y,.82))
 if not get(x,z,y+1):d.polygon([project(x,z,y+height),project(x+1,z,y+height),project(x+1,z+1,y+height),project(x,z+1,y+height)],fill=rgb(v,x,z,y,1.08))
normal='/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf';bold='/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf'
def font(size,b=False):return ImageFont.truetype(bold if b else normal,size)
d.text((70,53),"NEXORA 0.6",font=font(66,True),fill=(206,168,250))
d.text((76,132),"ЦИТАДЕЛЬ  /  НОВЫЙ ДЕКОР",font=font(29,True),fill=(138,228,241))
d.text((77,176),"Изометрическая схема точных блоков · не скриншот игры",font=font(22),fill=(176,186,202))
rx=1320;d.rounded_rectangle((rx,250,W-46,925),radius=22,fill=(22,28,44),outline=(73,64,100),width=2)
d.text((rx+28,277),f"+{added:,}".replace(',',' '),font=font(39,True),fill=(224,213,251))
d.text((rx+28,332),f"блоков • {groups} объектов",font=font(21),fill=(181,192,209))
d.line((rx+28,379,W-73,379),fill=(74,70,100),width=2)
for i,(title,sub,c) in enumerate([
 ("Фонтаны и сады","4 + 4 светящихся уголка",(138,228,241)),
 ("Кристальные святыни","8 магических скульптур",(154,94,216)),
 ("Клумбы и скамейки","8 + 8 мест отдыха",(223,148,181)),
 ("Фонари и шпили","8 + 4 новых акцента",(229,178,53)),
 ("Башенные флаги","6 пурпурно-золотых знамён",(206,168,250)),
 ("Арки и орнамент","4 арки · 4 ковровые линии",(71,144,131))]):
 yy=410+i*80
 d.ellipse((rx+28,yy+7,rx+43,yy+22),fill=c)
 d.text((rx+55,yy),title,font=font(20,True),fill=(230,230,241))
 d.text((rx+55,yy+29),sub,font=font(16),fill=(174,185,203))
d.text((77,1090),"Существующий спавн сохранён   •   17 NPC на местах   •   проходы открыты",font=font(29,True),fill=(214,222,237))
d.text((79,1140),"Дополнение к миру nexora_hub без пересоздания карты или замены исходных блоков",font=font(22),fill=(151,164,188))
im.save(out,optimize=True)
