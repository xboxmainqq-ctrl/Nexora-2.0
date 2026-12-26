"""Case kiosk diagram generated from actual additive case layout. Block colors are approximate."""
from pathlib import Path
from PIL import Image,ImageDraw,ImageFont
import sys
src,out=Path(sys.argv[1]),Path(sys.argv[2])
rows=[line.split('\t') for line in src.read_text().splitlines()]
W,H=1560,880
im=Image.new('RGB',(W,H),(15,19,32));d=ImageDraw.Draw(im)
normal='/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf';bold='/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf'
def f(s,b=False):return ImageFont.truetype(bold if b else normal,s)
d.text((52,40),"NEXORA 0.7  /  АЛЛЕЯ КЕЙСОВ",font=f(48,True),fill=(217,184,253))
d.text((54,104),"Три физических кейса на спавне · схема точной геометрии, не скриншот игры",font=f(21),fill=(175,193,215))
palette={529:(56,51,67),559:(220,219,206),169:(177,246,236),582:(153,92,217),41:(229,178,53),57:(60,208,198),168:(63,148,133),130:(38,64,69),54:(130,84,38),458:(146,104,57),63:(150,112,68)}
items=[("privilege","Кейс привилегий","/cases privilege","Эндер-сундук", (174,104,243)),("money","Денежный кейс","/cases money","Сундук в золотой оправе",(230,184,58)),("nxcoins","Кейс NXCoins","/cases nxcoins","Бочонок в бирюзовой оправе",(71,211,213))]
for i,(id,title,action,desc,accent) in enumerate(items):
    left=35+i*510
    d.rounded_rectangle((left,160,left+490,776),radius=22,fill=(22,28,44),outline=(75,67,103),width=2)
    d.text((left+245,193),title,font=f(30,True),fill=accent,anchor='mm')
    d.text((left+245,232),desc,font=f(20),fill=(182,194,212),anchor='mm')
    # View from west (+u=-x) and south (+v=z), so chest fronts and carpet are visible.
    cubes={}
    for x in range(-4,3):
        for z in range(-2,3):cubes[(-x,z,0)]=(529,0)
    for k,x,y,z,b,m in rows:
        if k==id:cubes[(-int(x),int(z),int(y))]=(int(b),int(m))
    def pr(u,v,y):return left+246+(u-v)*24, 547+(u+v)*11-y*27
    def rgb(b,m,fac):
        c=palette.get(b,(138,125,155))
        if b==171:c=(154,89,217) if m==10 else (231,178,52) if m==4 else (70,190,195)
        return tuple(min(255,int(v*fac)) for v in c)
    for (u,v,y),(b,m) in sorted(cubes.items(),key=lambda kv:(sum(kv[0]),kv[0][2],kv[0][0])):
        h=.08 if b==171 else .9 if b in (54,130) else 1
        if b==63:
            # Thin standing sign on a post, as in the actual block entity.
            d.line([pr(u+.5,v+.5,y),pr(u+.5,v+.5,y+.7)],fill=(109,76,45),width=4)
            d.polygon([pr(u+.5,v+.1,y+.5),pr(u+.5,v+.9,y+.5),pr(u+.5,v+.9,y+1.05),pr(u+.5,v+.1,y+1.05)],fill=(177,137,87),outline=(88,63,38))
            continue
        if (u+1,v,y) not in cubes or b==171:d.polygon([pr(u+1,v,y),pr(u+1,v+1,y),pr(u+1,v+1,y+h),pr(u+1,v,y+h)],fill=rgb(b,m,.76))
        if (u,v+1,y) not in cubes or b==171:d.polygon([pr(u,v+1,y),pr(u+1,v+1,y),pr(u+1,v+1,y+h),pr(u,v+1,y+h)],fill=rgb(b,m,.88))
        if (u,v,y+1) not in cubes:d.polygon([pr(u,v,y+h),pr(u+1,v,y+h),pr(u+1,v+1,y+h),pr(u,v+1,y+h)],fill=rgb(b,m,1.10))
        if b in (54,130,458):
            # Approximate native chest latch/wood bands on the visible front face.
            c=(211,162,69) if b!=458 else (87,63,41)
            d.line([pr(u+1.002,v,y+.56),pr(u+1.002,v+1,y+.56)],fill=(63,44,32),width=2)
            d.polygon([pr(u+1.004,v+.4,y+.39),pr(u+1.004,v+.6,y+.39),pr(u+1.004,v+.6,y+.7),pr(u+1.004,v+.4,y+.7)],fill=c)
    d.text((left+245,660),action,font=f(22,True),fill=(139,227,233),anchor='mm')
    d.text((left+245,704),"Подойди на цветной ковёр",font=f(19),fill=(224,230,240),anchor='mm')
    d.text((left+245,733),"или нажми на кейс",font=f(18),fill=(179,192,209),anchor='mm')
d.text((55,807),"102 новых блока • 3 защищённых контейнера • 3 вывески • предыдущий декор и NPC сохранены",font=f(22,True),fill=(222,229,242))
d.text((55,843),"Открывается меню ключей и наград. Ключ списывается только после отдельного подтверждения.",font=f(20),fill=(159,178,201))
im.save(out,optimize=True)
