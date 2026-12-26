"""Render exact HubLayout export as an explanatory isometric map, not a game screenshot."""
import struct, sys
import numpy as np
from PIL import Image, ImageDraw, ImageFont
path,out=sys.argv[1:3]
raw=open(path,'rb').read()
r,lo,hi=struct.unpack('>iii',raw[:12])
a=np.frombuffer(raw[12:],dtype='>u2').reshape((2*r+1,2*r+1,hi-lo+1))
# Colour approximations of actual block materials for the diagram.
palette={2:(75,142,78),38:(212,105,154),41:(229,178,53),49:(49,35,69),57:(60,208,198),63:(150,117,75),98:(132,135,147),155:(222,221,209),168:(71,144,131),169:(177,246,236),201:(165,124,189),241:(124,76,190),528:(45,45,56),529:(60,56,71),532:(57,54,67),534:(62,51,75),559:(223,222,215),582:(154,94,216),642:(68,67,81),791:(112,69,75),803:(223,148,181)}
def rgb(code,x,z,y,pct):
    c=palette.get(code>>4,(143,135,156))
    jitter=((x*43+z*13+y*71)%9)-4
    return tuple(int(np.clip(int(v*pct)+jitter,0,255)) for v in c)
def get(x,z,y):
    if x<0 or z<0 or y<0 or x>=a.shape[0] or z>=a.shape[1] or y>=a.shape[2]:return 0
    return int(a[x,z,y])
# Main composition: visible top, east and south faces in painter's depth order.
W,H=1760,1200
im=Image.new('RGB',(W,H),(15,19,32))
d=ImageDraw.Draw(im)
for y in range(H):
    f=y/H
    d.line((0,y,W,y),fill=(int(13+14*f),int(18+10*f),int(36+13*f)))
def project(x,z,y):
    x-=r;z-=r;y+=lo
    return 650+(x-z)*5.5, 600+(x+z)*2.65-(y-70)*5.5
coords=np.argwhere(a!=0).tolist()
coords.sort(key=lambda t:(sum(t),t[2],t[0],t[1]))
for x,z,y in coords:
    v=get(x,z,y)
    if not get(x+1,z,y):
        d.polygon([project(x+1,z,y),project(x+1,z+1,y),project(x+1,z+1,y+1),project(x+1,z,y+1)],fill=rgb(v,x,z,y,.68))
    if not get(x,z+1,y):
        d.polygon([project(x,z+1,y),project(x+1,z+1,y),project(x+1,z+1,y+1),project(x,z+1,y+1)],fill=rgb(v,x,z,y,.82))
    if not get(x,z,y+1):
        d.polygon([project(x,z,y+1),project(x+1,z,y+1),project(x+1,z+1,y+1),project(x,z+1,y+1)],fill=rgb(v,x,z,y,1.08))
fnt='/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf';bold='/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf'
def font(size,b=False):return ImageFont.truetype(bold if b else fnt,size=size)
d.text((70,53),"NEXORA",font=font(68,True),fill=(206,168,250))
d.text((76,132),"ЦИТАДЕЛЬ  /  СПАВН",font=font(29,True),fill=(138,228,241))
d.text((77,176),"Изометрическая схема точных блоков · не скриншот игры",font=font(22),fill=(176,186,202))
# Right legend / plan.
rx=1320
d.rounded_rectangle((rx,250,W-46,900),radius=22,fill=(22,28,44),outline=(73,64,100),width=2)
d.text((rx+28,277),"151 × 151",font=font(39,True),fill=(224,213,251))
d.text((rx+28,332),"блоков в диаметре",font=font(21),fill=(181,192,209))
d.line((rx+28,379,W-73,379),fill=(74,70,100),width=2)
for i,(title,sub,c) in enumerate([
 ("Северо-запад","Магазин · скупщик",(229,178,53)),
 ("Северо-восток","Квесты · фермер",(60,208,198)),
 ("Юго-восток","Донат · кейсы",(154,94,216)),
 ("Юго-запад","Киты · главное меню",(71,144,131)),
 ("Два выхода","Случайный выход · гриф",(138,228,241)),
 ("Центр","Кристалл и точка входа",(206,168,250))]):
    yy=410+i*75
    d.ellipse((rx+28,yy+7,rx+43,yy+22),fill=c)
    d.text((rx+55,yy),title,font=font(23,True),fill=(230,230,241))
    d.text((rx+55,yy+29),sub,font=font(18),fill=(174,185,203))
d.text((77,1090),f"{len(coords):,}".replace(',',' ')+" блоков   •   10 интерактивных вывесок   •   безопасная территория",font=font(30,True),fill=(214,222,237))
d.text((79,1140),"Отдельный мир nexora_hub · оригинальная постройка для NEXORA 0.3",font=font(22),fill=(151,164,188))
im.save(out,optimize=True)
