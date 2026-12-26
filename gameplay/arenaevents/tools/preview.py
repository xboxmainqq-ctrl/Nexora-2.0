"""Isometric diagram from actual ArenaLayout blocks, not a game screenshot."""
import struct,sys
import numpy as np
from PIL import Image,ImageDraw,ImageFont
src,out=sys.argv[1:3]
raw=open(src,'rb').read();r,lo,hi=struct.unpack('>iii',raw[:12]);a=np.frombuffer(raw[12:],dtype='>u2').reshape((2*r+1,2*r+1,hi-lo+1))
colors={41:(223,178,55),57:(70,217,206),155:(219,224,217),168:(68,140,132),169:(177,246,236),528:(46,45,56),529:(60,55,70),532:(57,54,67),534:(62,51,75),559:(223,222,215),582:(160,100,215),642:(68,67,81)}
W,H=1440,940
im=Image.new('RGB',(W,H),(15,19,32));d=ImageDraw.Draw(im)
for y in range(H):
 f=y/H;d.line((0,y,W,y),fill=(int(13+14*f),int(18+10*f),int(36+13*f)))
def project(x,z,y):return 515+(x-z)*7.3,490+(x+z-2*r)*3.6-(y+lo-70)*9.4
def get(x,z,y):return int(a[x,z,y]) if 0<=x<a.shape[0] and 0<=z<a.shape[1] and 0<=y<a.shape[2] else 0
def rgb(v,x,z,y,pct):return tuple(int(np.clip(int(c*pct)+((x*43+z*13+y*71)%9)-4,0,255)) for c in colors.get(v,(141,136,157)))
coords=np.argwhere(a!=0).tolist();coords.sort(key=lambda t:(sum(t),t[2],t[0],t[1]))
for x,z,y in coords:
 v=get(x,z,y)
 if not get(x+1,z,y):d.polygon([project(x+1,z,y),project(x+1,z+1,y),project(x+1,z+1,y+1),project(x+1,z,y+1)],fill=rgb(v,x,z,y,.68))
 if not get(x,z+1,y):d.polygon([project(x,z+1,y),project(x+1,z+1,y),project(x+1,z+1,y+1),project(x,z+1,y+1)],fill=rgb(v,x,z,y,.82))
 if not get(x,z,y+1):d.polygon([project(x,z,y+1),project(x+1,z,y+1),project(x+1,z+1,y+1),project(x,z+1,y+1)],fill=rgb(v,x,z,y,1.08))
normal='/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf';bold='/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf'
def font(size,b=False):return ImageFont.truetype(bold if b else normal,size)
d.text((55,38),"NEXORA 0.5",font=font(55,True),fill=(213,176,253))
d.text((57,102),"АРЕНА ФИЗИЧЕСКИХ ИВЕНТОВ",font=font(26,True),fill=(136,226,240))
d.text((59,142),"Схема точных блоков · не скриншот игры",font=font(18),fill=(173,186,206))
rx=1030;d.rounded_rectangle((rx,230,1398,760),radius=18,fill=(26,31,49),outline=(81,65,112),width=2)
d.text((rx+23,258),"73 × 73",font=font(46,True),fill=(223,208,250))
d.text((rx+23,318),"блоков • отдельный мир",font=font(20),fill=(184,194,214))
for i,(title,lines,col) in enumerate([
 ("Захват кристалла",["Кольцо в центре","180 монет + ключ"],(211,175,75)),
 ("Мистический сундук",["Случайный пьедестал","140 монет + ключ"],(182,118,232)),
 ("Соло-сундук",["60 монет / 1 раз в день","без ключа"],(140,224,230)),
 ("8 точек появления",["Без урона и потери вещей","Возврат в прежний мир"],(142,198,229))]):
 y=368+i*94
 d.ellipse((rx+25,y+6,rx+40,y+21),fill=col)
 d.text((rx+50,y),title,font=font(20,True),fill=(226,228,245))
 for j,line in enumerate(lines):d.text((rx+50,y+30+j*23),line,font=font(16),fill=(178,188,207))
d.text((57,850),f"{len(coords):,}".replace(',',' ')+" блоков   •   8 пьедесталов   •   центральная зона захвата",font=font(26,True),fill=(213,222,237))
d.text((58,891),"Игроки входят через /arenaevent. Сундук появляется только во время своего раунда.",font=font(19),fill=(150,165,191))
im.save(out,optimize=True)
