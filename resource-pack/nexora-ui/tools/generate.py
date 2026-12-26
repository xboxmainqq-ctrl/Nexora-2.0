"""Generate original NEXORA theme from geometric primitives; no imported Minecraft pixels."""
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont
import json, math, sys
BASE=Path(__file__).resolve().parents[1]
OUT=BASE/'pack'
UI=OUT/'textures/ui'
UI.mkdir(parents=True,exist_ok=True)
(OUT/'font').mkdir(exist_ok=True)
GOLD='#ffd17c'; LIGHT='#fff0c8'; VIOLET='#b985ff'; PALE='#e8ccff'; NAVY='#20142f'; PLUM='#3d245a'; GLINT='#ffe7a7'
NAMES=[
 'logo','coins','nxcoins','key','rank','pvp','pve','online','ping','home','shop','auction','quest','clan','case','gift',
 'dungeon','events','clock','settings','warp','back','close','confirm','hunt','farm','kit','donate','warning','star','menu','arrow'
]
def line(d,points,fill=GOLD,w=3): d.line(points,fill=fill,width=w,joint='curve')
def poly(d,points,fill=GOLD,outline=NAVY):
 d.polygon(points,fill=fill,outline=outline,width=1)
def box(d,b,fill,outline=None,w=1):d.rectangle(b,fill=fill,outline=outline,width=w)
def ell(d,b,fill,outline=None,w=1):d.ellipse(b,fill=fill,outline=outline,width=w)
def crystal(d,x=16,y=16,dy=10,dx=7):
 poly(d,[(x,y-dy),(x+dx,y-3),(x+dx-1,y+4),(x,y+dy),(x-dx+1,y+4),(x-dx,y-3)],VIOLET,GOLD)
 poly(d,[(x,y-dy),(x,y+dy),(x-dx+1,y+4),(x-dx,y-3)],PALE,None)
 line(d,[(x,y-dy+1),(x,y+dy-1)],LIGHT,1)
def sword(d,x,y,flip=False):
 points=[(x,y),(x+10,y-10)] if not flip else [(x,y),(x-10,y-10)]
 line(d,points,NAVY,6);line(d,points,LIGHT,3)
 if not flip:
  poly(d,[(x+8,y-11),(x+12,y-12),(x+11,y-8)],GOLD,None);line(d,[(x-2,y-2),(x+3,y+3)],GOLD,3);line(d,[(x-1,y+1),(x-4,y+4)],VIOLET,3)
 else:
  poly(d,[(x-8,y-11),(x-12,y-12),(x-11,y-8)],GOLD,None);line(d,[(x+2,y-2),(x-3,y+3)],GOLD,3);line(d,[(x+1,y+1),(x+4,y+4)],VIOLET,3)
def star_points(cx,cy,r1,r2,n=5):
 return [(cx+math.sin(i*math.pi/n)* (r1 if i%2==0 else r2),cy-math.cos(i*math.pi/n)*(r1 if i%2==0 else r2)) for i in range(2*n)]
def draw_icon(name,frame=True):
 im=Image.new('RGBA',(32,32));d=ImageDraw.Draw(im)
 if frame:
  # Original medallion shape; 1px transparent gutter and luminous metallic outline.
  poly(d,[(7,2),(24,2),(30,8),(30,24),(24,30),(7,30),(2,24),(2,8)],'#1a1027',None)
  poly(d,[(7,3),(24,3),(29,8),(29,23),(24,28),(7,28),(3,23),(3,8)],'#452968','#ad78e8')
  line(d,[(7,4),(24,4),(28,8)],'#e5ba74',1)
  line(d,[(5,24),(8,27),(24,27)],'#7950a6',1)
 if name=='logo':
  crystal(d,16,16,11,8)
 elif name=='coins':
  ell(d,(6,7,24,24),'#8f5b2a',LIGHT,2);ell(d,(8,8,22,22),GOLD,'#fce4a0',2)
  line(d,[(15,11),(12,14),(18,15),(12,18),(16,20)],'#8d5427',2)
 elif name=='nxcoins':
  poly(d,[(16,5),(25,10),(25,21),(16,26),(7,21),(7,10)],VIOLET,GOLD)
  line(d,[(12,21),(12,11),(20,21),(20,11)],LIGHT,3)
 elif name=='key':
  ell(d,(6,6,16,16),GOLD,LIGHT,1);ell(d,(9,9,13,13),PLUM)
  line(d,[(14,15),(24,24)],GOLD,4);line(d,[(21,20),(25,17)],LIGHT,3);line(d,[(24,23),(27,20)],LIGHT,2)
 elif name=='rank':
  poly(d,[(6,11),(11,18),(16,8),(21,18),(26,11),(23,24),(9,24)],GOLD,LIGHT)
  for x in (9,16,23):ell(d,(x-1,10,x+1,12),LIGHT)
 elif name=='pvp':
  sword(d,9,21);sword(d,23,21,True)
 elif name=='pve':
  poly(d,[(7,7),(25,7),(24,17),(21,22),(16,26),(11,22),(8,17)],GOLD,LIGHT)
  poly(d,[(10,10),(22,10),(21,17),(16,22),(11,17)],PLUM,None);line(d,[(12,15),(15,18),(21,12)],LIGHT,3)
 elif name=='online':
  ell(d,(11,6,21,16),LIGHT,GOLD,1);d.rounded_rectangle((7,17,25,25),radius=4,fill=GOLD,outline=LIGHT,width=1)
 elif name=='ping':
  for x,h in zip((6,11,16,21),(5,9,13,17)): d.rounded_rectangle((x,25-h,x+3,24),radius=1,fill=LIGHT if x==21 else GOLD)
 elif name=='home':
  poly(d,[(5,14),(16,5),(27,14),(23,14),(23,25),(9,25),(9,14)],GOLD,LIGHT);box(d,(14,17,18,24),PLUM)
 elif name=='shop':
  box(d,(8,12,24,25),VIOLET,LIGHT,1);poly(d,[(6,12),(9,6),(23,6),(26,12),(24,15),(8,15)],GOLD,LIGHT);box(d,(13,17,19,24),NAVY)
 elif name=='auction':
  line(d,[(6,11),(24,11)],GOLD,4);poly(d,[(24,6),(27,11),(24,16)],LIGHT,None)
  line(d,[(26,21),(8,21)],PALE,4);poly(d,[(8,16),(5,21),(8,26)],VIOLET,None)
 elif name=='quest':
  box(d,(9,6,23,25),GOLD,LIGHT);box(d,(6,6,10,9),LIGHT);box(d,(21,23,26,26),LIGHT)
  line(d,[(12,12),(20,12)],'#754823',2);line(d,[(12,16),(20,16)],'#754823',2);line(d,[(12,20),(17,20)],'#754823',2)
 elif name=='clan':
  for x,y in [(9,11),(23,11),(16,9)]:ell(d,(x-3,y-3,x+3,y+3),GOLD,LIGHT)
  for x,y in [(9,16),(23,16),(16,15)]: d.rounded_rectangle((x-5,y,x+5,24),radius=2,fill=VIOLET if x!=16 else GOLD,outline=LIGHT,width=1)
 elif name=='case':
  d.rounded_rectangle((6,8,26,24),radius=2,fill=VIOLET,outline=GOLD,width=2);line(d,[(7,15),(25,15)],GOLD,2);box(d,(14,14,18,20),LIGHT,NAVY)
 elif name=='gift':
  box(d,(7,13,25,25),VIOLET,GOLD,1);box(d,(6,10,26,15),GOLD,LIGHT);box(d,(14,10,18,25),GOLD)
  line(d,[(16,10),(10,9),(9,6),(12,6),(16,10),(20,6),(23,6),(22,9),(16,10)],LIGHT,2)
 elif name=='dungeon':
  for x in (7,14,21):box(d,(x,6,x+4,10),GOLD)
  box(d,(7,10,25,25),VIOLET,GOLD,2);d.rounded_rectangle((13,14,19,25),radius=3,fill=NAVY,outline=GOLD)
 elif name=='events':
  poly(d,[(8,7),(23,7),(21,16),(16,21),(11,16)],GOLD,LIGHT);line(d,[(16,20),(16,24),(9,24),(23,24)],LIGHT,3)
  line(d,[(8,9),(5,9),(7,15),(12,17)],GOLD,2);line(d,[(23,9),(26,9),(24,15),(20,17)],GOLD,2)
 elif name=='clock':
  ell(d,(6,6,26,26),GOLD,LIGHT,2);ell(d,(9,9,23,23),PLUM);line(d,[(16,10),(16,17),(21,20)],LIGHT,3)
 elif name=='settings':
  ell(d,(8,8,24,24),GOLD,LIGHT,1)
  for a in range(0,360,45):
   r=math.radians(a);x=int(16+10*math.cos(r));y=int(16+10*math.sin(r));box(d,(x-2,y-2,x+2,y+2),GOLD)
  ell(d,(12,12,20,20),PLUM,LIGHT,1)
 elif name=='warp':
  poly(d,[(16,5),(24,8),(25,16),(16,26),(7,16),(8,8)],GOLD,LIGHT)
  ell(d,(12,10,20,18),PLUM,LIGHT,1);ell(d,(14,12,18,16),PALE)
 elif name=='back':
  line(d,[(24,17),(10,17),(15,11)],LIGHT,4);line(d,[(10,17),(15,23)],LIGHT,4)
 elif name=='close':
  line(d,[(8,8),(24,24)],LIGHT,4);line(d,[(24,8),(8,24)],LIGHT,4)
 elif name=='confirm':
  line(d,[(7,17),(13,23),(25,9)],'#d9ffcc',4)
 elif name=='hunt':
  ell(d,(7,7,25,25),None,GOLD,2);ell(d,(12,12,20,20),None,LIGHT,2)
  line(d,[(16,4),(16,10)],LIGHT,2);line(d,[(16,22),(16,28)],LIGHT,2);line(d,[(4,16),(10,16)],LIGHT,2);line(d,[(22,16),(28,16)],LIGHT,2)
 elif name=='farm':
  line(d,[(16,7),(16,26)],GOLD,3)
  for y in [10,15,20]:
   poly(d,[(16,y+3),(8,y-2),(9,y+3),(16,y+5)],GOLD,LIGHT)
   poly(d,[(16,y+3),(24,y-2),(23,y+3),(16,y+5)],GOLD,LIGHT)
 elif name=='kit':
  d.rounded_rectangle((7,8,25,25),radius=3,fill=VIOLET,outline=GOLD,width=2);line(d,[(13,8),(13,5),(19,5),(19,8)],LIGHT,2)
  box(d,(14,12,18,21),GOLD);box(d,(11,15,21,18),GOLD)
 elif name=='donate':
  poly(d,[(16,6),(26,13),(16,26),(6,13)],GOLD,LIGHT);line(d,[(6,13),(26,13),(16,6),(16,26)],'#fff0c8',2)
 elif name=='warning':
  poly(d,[(16,6),(27,24),(5,24)],GOLD,LIGHT);line(d,[(16,12),(16,18)],NAVY,3);ell(d,(15,20,17,22),NAVY)
 elif name=='star':
  poly(d,star_points(16,16,11,5),GOLD,LIGHT)
 elif name=='menu':
  for x in (7,14,21):
   for y in (7,14,21):box(d,(x,y,x+4,y+4),LIGHT if x==14 and y==14 else GOLD)
 elif name=='arrow':
  line(d,[(8,16),(23,16),(17,10)],LIGHT,4);line(d,[(23,16),(17,22)],LIGHT,4)
 return im
def compact_icon(name):
 # Keep the 32px glyph cell used successfully in Bedrock, but paint only a
 # 14px pictogram. Drop the ornate medallion so the small icon is legible.
 # Place art near left edge (instead of horizontally centered) to reduce
 # advance on implementations that measure the rightmost occupied column.
 art=draw_icon(name,frame=False)
 box=art.getchannel('A').getbbox()
 art=art.crop(box)
 max_side=14
 factor=max_side/max(art.size)
 w=max(1,round(art.width*factor));h=max(1,round(art.height*factor))
 art=art.resize((w,h),Image.Resampling.LANCZOS)
 # Remove imperceptible low-alpha antialias fringe but retain the high contrast shape.
 alpha=art.getchannel('A').point(lambda a: 0 if a<24 else a)
 art.putalpha(alpha)
 cell=Image.new('RGBA',(32,32))
 cell.alpha_composite(art,(1,(32-h)//2))
 return cell

atlas=Image.new('RGBA',(512,512));icons={};compact={}
for i,name in enumerate(NAMES):
 icon=draw_icon(name); icons[name]=icon;atlas.alpha_composite(icon,((i%16)*32,(i//16)*32))
 j=i+32
 small=compact_icon(name);compact[name]=small;atlas.alpha_composite(small,((j%16)*32,(j//16)*32))
atlas.save(OUT/'font/glyph_E3.png')
# Alpha masks are reproduced by basic geometry, nothing imported from vanilla.
def hotbar(n):
 im=Image.new('RGBA',(20,22));d=ImageDraw.Draw(im)
 for y in range(22):
  for x in range(20):
   if 2<=x<18 and 3<=y<19:
    # dark violet gradation, alpha identical to native slot interior
    t=(y-3)/15; c=(round(56-24*t),round(32-11*t),round(80-22*t),186)
   elif y==0 or y==21:c=(20,12,31,255)
   elif y==1 or y==20:c=(105,65,147,255)
   elif y==2:c=(156,112,202,255)
   elif y==19:c=(58,35,94,255)
   elif x in (0,19):c=(42,24,65,255)
   else:c=(89,51,128,255)
   im.putpixel((x,y),c)
 # Tiny gold accent on outermost slots; does not occupy item region.
 if n in (0,8):
  x=1 if n==0 else 18;d.line([(x,1),(x,2)],fill=GOLD,width=1)
 return im
for n in range(9):hotbar(n).save(UI/f'hotbar_{n}.png')
for name in ['hotbar_start_cap','hotbar_end_cap']:
 im=Image.new('RGBA',(1,22),(20,12,31,255));im.save(UI/f'{name}.png')
def focus(size):
 im=Image.new('RGBA',(size,size))
 for y in range(size):
  for x in range(size):
   if 4<=x<size-4 and 4<=y<size-4:continue
   depth=min(x,y,size-1-x,size-1-y)
   if (x==0 or x==size-1) and 0<y<size-1:c=(34,13,53,174)
   elif depth==0:c=(28,15,44,255)
   elif depth==1:c=(160,103,54,255)
   elif depth==2:c=(255,216,130,255)
   else:c=(110,63,160,255)
   if depth==2 and (x<=5 or x>=size-6) and (y<=5 or y>=size-6):c=(255,244,198,255)
   im.putpixel((x,y),c)
 return im
for name,size in [('selected_hotbar_slot',24),('pocket_ui_highlight_slot',24),('pocket_ui_highlight_selected_slot',16)]:
 focus(size).save(UI/f'{name}.png')
# Opaque neutral-light accent retains native dark text labels and item/stack contrast.
def slot(size):
 im=Image.new('RGBA',(size,size));d=ImageDraw.Draw(im)
 edge=3 if size==28 else 2
 for y in range(size):
  for x in range(size):
   if x==0 or y==0:c=(61,38,86,255)
   elif x==size-1 or y==size-1:c=(224,199,251,255)
   elif x<edge or y<edge:c=(105,73,137,255)
   elif x>=size-edge or y>=size-edge:c=(160,130,193,255)
   else:
    t=(y-edge)/max(1,size-edge*2)
    c=(round(113-17*t),round(79-13*t),round(147-18*t),255)
   im.putpixel((x,y),c)
 return im
for n,sz in [('item_cell',16),('slot_enabled_pocket',28)]:slot(sz).save(UI/f'{n}.png')
Image.new('RGBA',(1,1),(228,174,79,255)).save(UI/'highlight_slot.png')
# pack icon and typography: use local font only for generated preview/pack icon artwork.
def font(size,bold=False):
 p='/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf' if bold else '/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf'
 return ImageFont.truetype(p,size)
pack=Image.new('RGBA',(256,256),'#20132f');d=ImageDraw.Draw(pack)
for y in range(256):
 shade=int(18+20*(1-y/256));d.line((0,y,255,y),fill=(shade+15,shade,shade+30,255))
d.rounded_rectangle((9,9,246,246), radius=25, outline='#a466db',width=3)
d.rounded_rectangle((17,17,238,238), radius=19, outline='#dca65c',width=2)
gem=icons['logo'].resize((128,128),Image.Resampling.NEAREST);pack.alpha_composite(gem,(64,30))
d.text((128,185),'NEXORA',font=font(31,True),fill=LIGHT,anchor='mm')
d.text((128,218),'AMETHYST  •  GOLD',font=font(12,True),fill=VIOLET,anchor='mm')
pack.save(OUT/'pack_icon.png')
# UI sidecar dimensions and nine-slice metadata match the official v1.26.60.5 sample.
def sidecar(name,size,edges):
 (UI/f'{name}.json').write_text(json.dumps({'nineslice_size':edges,'base_size':list(size)},indent=2)+'\n',encoding='utf-8')
slot(10).save(UI/'cell_image.png')
for name,size,edges in [
 ('pocket_ui_highlight_slot',(24,24),4),('pocket_ui_highlight_selected_slot',(16,16),5),
 ('item_cell',(16,16),1),('cell_image',(5,5),1),('hotbar_start_cap',(1,22),[1,1,1,1]),('hotbar_end_cap',(1,22),[1,1,1,1]),
 ('highlight_slot',(1,1),1)
]:sidecar(name,size,edges)
def panel(opaque_corner):
 im=Image.new('RGBA',(16,16))
 for y in range(16):
  for x in range(16):
   if opaque_corner:
    # Rounded native dialog's corner coverage; bottom-right shadow is asymmetric.
    lo={0:3,1:2,2:1,13:1,14:2,15:3}.get(y,0)
    hi={0:12,1:13,2:14,13:15,14:14,15:13}.get(y,15)
    if x<lo or x>hi:continue
   depth=min(x,y,15-x,15-y)
   if depth==0:c=(54,28,79,255)
   elif y==1 or x==1:c=(248,231,255,255)
   elif y==14 or x==14:c=(118,81,151,255)
   elif depth==2:c=(167,118,204,255)
   elif depth==3:c=(231,188,102,255) # subtle warm metallic inner edge
   else:c=(211,192,226,255)
   im.putpixel((x,y),c)
 return im
panel(True).save(UI/'dialog_background_opaque.png')
panel(False).save(UI/'background_panel.png')
for n in ('dialog_background_opaque','background_panel'):sidecar(n,(16,16),4)
header=Image.new('RGBA',(5,8));colors=[(65,40,89,255),(250,235,255,255),(214,192,230,255),(214,192,230,255),(244,198,115,255),(98,60,130,255),(47,29,71,143),(39,22,58,64)]
for y,c in enumerate(colors):
 for x in range(5):header.putpixel((x,y),c)
header.save(UI/'header_bar.png');sidecar('header_bar',(5,8),[3,3,3,6])
Image.new('RGBA',(3,3),(30,17,45,255)).save(UI/'dark_bg.png');sidecar('dark_bg',(3,3),1)
outline=Image.new('RGBA',(4,4),(62,36,89,255))
for x,y in [(1,1),(2,1),(1,2),(2,2)]:outline.putpixel((x,y),(0,0,0,0))
for y in range(4):outline.putpixel((3,y),(113,76,151,255))
outline.save(UI/'panel_outline.png');sidecar('panel_outline',(4,4),1)
# Optional PNG mockup preview, explicitly not a Bedrock image. All visual assets are generated above.
def text(d,x,y,s,size=20,color='#eeedf4',bold=False,anchor='lt'):
 d.text((x,y),s,font=font(size,bold),fill=color,anchor=anchor)
def nine(name,w,h,edge=4,scale=3):
 src=Image.open(UI/f'{name}.png').convert('RGBA');sw,sh=src.size
 src=src.resize((sw*scale,sh*scale),Image.Resampling.NEAREST);sw,sh=src.size
 e=edge*scale;out=Image.new('RGBA',(w,h))
 xs=[0,e,sw-e,sw];ys=[0,e,sh-e,sh];tx=[0,e,w-e,w];ty=[0,e,h-e,h]
 for i in range(3):
  for j in range(3):
   crop=src.crop((xs[i],ys[j],xs[i+1],ys[j+1]))
   out.alpha_composite(crop.resize((tx[i+1]-tx[i],ty[j+1]-ty[j]),Image.Resampling.NEAREST),(tx[i],ty[j]))
 return out
def render_preview(path):
 W,H=1600,1050
 im=Image.new('RGBA',(W,H),'#140d20');d=ImageDraw.Draw(im)
 # subdued cinematic original gradient/noisy high contrast backdrop
 for y in range(H):
  for x in range(W):
   a=max(0,1-math.hypot((x-450)/1000,(y-260)/850));b=max(0,1-math.hypot((x-1440)/850,(y-700)/700))
   im.putpixel((x,y),(int(16+24*a+12*b),int(11+11*a+4*b),int(28+35*a+17*b),255))
 d=ImageDraw.Draw(im)
 # Header composition
 im.alpha_composite(icons['logo'].resize((66,66),Image.Resampling.NEAREST),(55,40))
 text(d,135,40,'N E X O R A  /  0.7',38,LIGHT,True)
 text(d,137,94,'AMETHYST & GOLD     •     BEDROCK UI SKIN',19,'#c29ae9',True)
 text(d,1544,55,'1.26.60',25,GOLD,True,'rt')
 text(d,1544,88,'визуальный макет',16,'#d1bedd',False,'rt')
 d.line((55,133,1545,133),fill='#74528f',width=2)
 # chest geometry preview, exact skin displayed
 panel_im=nine('dialog_background_opaque',784,620,4,4)
 im.alpha_composite(panel_im,(56,185));d=ImageDraw.Draw(im)
 text(d,80,155,'01   •   ИНТЕРФЕЙС СУНДУКА',18,'#d2aff2',True)
 im.alpha_composite(icons['menu'].resize((32,32),Image.Resampling.NEAREST),(88,213))
 text(d,131,217,'NEXORA   •   Главное меню',24,'#40215d',True)
 # 9x6 double chest, actual original panel + slot visuals. Icons illustrate glyph catalogue (not fake item texture substitutions).
 s=70; gap=9; x0=95;y0=265
 glyph_slots={10:'shop',11:'auction',12:'quest',13:'pve',14:'hunt',15:'dungeon',16:'events',
              19:'clan',20:'case',21:'gift',22:'coins',23:'nxcoins',24:'kit',25:'donate',
              28:'home',29:'warp',30:'settings',31:'rank',32:'pvp',33:'online',34:'ping',
              45:'back',49:'logo',53:'close'}
 for i in range(54):
  x=x0+(i%9)*(s+gap);y=y0+(i//9)*(s+gap)
  im.alpha_composite(Image.open(UI/'cell_image.png').convert('RGBA').resize((s,s),Image.Resampling.NEAREST),(x,y))
  if i in glyph_slots:im.alpha_composite(icons[glyph_slots[i]].resize((46,46),Image.Resampling.NEAREST),(x+12,y+12))
 # highlight one selected slot
 x=x0+4*(s+gap);y=y0+(13//9)*(s+gap)
 im.alpha_composite(focus(24).resize((82,82),Image.Resampling.NEAREST),(x-6,y-6))
 d=ImageDraw.Draw(im);text(d,94,746,'54 слота • стандартное управление • без замены JSON UI',15,'#482663',True)
 text(d,94,777,'Глифы здесь иллюстрируют категории; сервер сохраняет обычные иконки предметов.',13,'#553c65')
 # glyph-driven scoreboard example
 text(d,892,155,'02   •   СКОРБОРД / ГЛИФЫ',18,'#d2aff2',True)
 d.rounded_rectangle((895,185,1545,525),radius=22,fill='#1d1329',outline='#76539c',width=2)
 d.rounded_rectangle((908,199,1532,270),radius=14,fill='#3a2352',outline='#a477cd',width=2)
 im.alpha_composite(icons['logo'].resize((42,42),Image.Resampling.NEAREST),(930,211))
 d=ImageDraw.Draw(im);text(d,985,216,'NEXORA',30,LIGHT,True);text(d,1510,226,'0.7',19,GOLD,True,'rt')
 info=[('rank','Привилегия','HERO'),('coins','Монеты','153 842'),('nxcoins','NXCoins','42'),('key','Ключи','15'),('pvp','Убийства','21'),('online','Онлайн','12 / 100'),('ping','Пинг','38 ms')]
 for i,(g,l,val) in enumerate(info):
  yy=284+i*32
  im.alpha_composite(compact[g].resize((25,25),Image.Resampling.NEAREST),(930,yy))
  d=ImageDraw.Draw(im);text(d,969,yy+3,l,19,'#cbb9d9');text(d,1508,yy+3,val,19,LIGHT if i!=1 else GOLD,True,'rt')
 # hotbar demonstration
 text(d,892,552,'03   •   ВЫБРАННЫЙ СЛОТ И ХОТБАР',18,'#d2aff2',True)
 d.rounded_rectangle((895,583,1545,758),radius=20,fill='#23142f',outline='#76539c',width=2)
 xstart=930;ys=625;sc=3
 for i in range(9):
  x=xstart+i*60;im.alpha_composite(hotbar(i).resize((60,66),Image.Resampling.NEAREST),(x,ys))
  if i in (0,1,2,3,4,5):im.alpha_composite(icons[['pvp','pve','coins','farm','case','gift'][i]].resize((38,38),Image.Resampling.NEAREST),(x+11,ys+14))
 im.alpha_composite(focus(24).resize((72,72),Image.Resampling.NEAREST),(xstart+2*60-6,ys-3))
 d=ImageDraw.Draw(im);text(d,929,712,'Золотой фокус • прозрачность предметной области сохранена',15,'#d7c6e2')
 # glyph strip
 text(d,55,838,'04   •   32 ОРИГИНАЛЬНЫХ ИКОНКИ + КОМПАКТНЫЕ HUD',18,'#d2aff2',True)
 for i,name in enumerate(NAMES):
  xx=55+(i%16)*93;yy=875+(i//16)*63
  im.alpha_composite(icons[name].resize((43,43),Image.Resampling.NEAREST),(xx+17,yy))
 d=ImageDraw.Draw(im);text(d,55,1021,'Дизайн-превью (не скриншот Minecraft). Реальный Bedrock интерфейс сохраняет размеры, текстовые привязки и управление.',15,'#a58eb8')
 im.convert('RGB').save(path,quality=95)
def compare_preview(path):
 W,H=1300,760
 im=Image.new('RGBA',(W,H),'#1c112a');d=ImageDraw.Draw(im)
 text(d,52,40,'NEXORA 0.7  /  COMPACT HUD',34,LIGHT,True)
 text(d,53,92,'Одни и те же клетки 32 × 32 px • одинаковый масштаб 3×',19,'#cbb3e8')
 d.line((52,132,1248,132),fill='#73519c',width=2)
 sample=['rank','coins','nxcoins','key','pvp','online','ping','clock','logo']
 text(d,52,173,'0.6 / Полные глифы E300–E31F',23,PALE,True)
 text(d,1246,173,'29 px',23,GOLD,True,'rt')
 text(d,52,379,'0.7 / Компакт HUD E320–E33F',23,PALE,True)
 text(d,1246,379,'≤ 14 px',23,GOLD,True,'rt')
 for row,items in enumerate((icons,compact)):
  y=220+row*206
  for i,name in enumerate(sample):
   x=53+i*132
   d.rounded_rectangle((x,y,x+103,y+103),8,fill='#302044',outline='#68508b',width=1)
   im.alpha_composite(items[name].resize((96,96),Image.Resampling.NEAREST),(x+3,y+3))
   d=ImageDraw.Draw(im);text(d,x+52,y+120,name,14,'#D6C1EF',False,'mt')
 text(d,52,648,'Фактические размеры рисунка: 29×29 → до 14×14 пикселей (примерно −52% по стороне).',19,LIGHT,True)
 text(d,52,689,'Измерение атласа, не скриншот игры. Точный вид и интервалы зависят от рендерера Bedrock.',16,'#c5afd7')
 im.convert('RGB').save(path,quality=95)
if len(sys.argv)>1:render_preview(Path(sys.argv[1]))
if len(sys.argv)>2:compare_preview(Path(sys.argv[2]))
