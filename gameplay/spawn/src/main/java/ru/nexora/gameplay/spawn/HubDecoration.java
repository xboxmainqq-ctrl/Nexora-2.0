package ru.nexora.gameplay.spawn;

import cn.nukkit.block.BlockID;
import java.util.*;

/** Additive overlay for the exact v1 NEXORA citadel. Never emits replacement blocks. */
public final class HubDecoration implements BlockID {
    public record Point(int x,int y,int z){}
    public record Material(int id,int data){}
    public record Addition(Point point,Material material,String group,String category){}
    public static final int FLOOR=HubLayout.FLOOR;
    private static final int DARK=POLISHED_BLACKSTONE_BRICKS,LIGHT=QUARTZ_BRICKS,PURPLE=AMETHYST_BLOCK,GOLD=GOLD_BLOCK,LAMP=SEA_LANTERN;
    // v0.5 installed NPC stations. Entire pavilion interiors and center arrival routes also stay open.
    private static final int[][] NPC={
        {-6,16},{5,16},{-35,-31},{-25,-31},{-30,-28},{5,-16},{-6,-16},
        {25,-31},{35,-31},{30,-28},{25,31},{35,31},{30,28},{-35,31},{-25,31},{0,-51},{0,50}
    };
    public static List<Point> protectedNpcFeet(){return Arrays.stream(NPC).map(a->new Point(a[0],FLOOR+1,a[1])).toList();}
    private final HubLayout original;
    private final Map<Point,Addition> plan=new LinkedHashMap<>();
    private final Map<Point,Material> anchors=new LinkedHashMap<>();
    private String group,category;

    public HubDecoration(HubLayout original){this.original=Objects.requireNonNull(original);build();}
    public Collection<Addition> additions(){return List.copyOf(plan.values());}
    public Map<Point,Material> anchors(){return Collections.unmodifiableMap(anchors);}
    public int count(){return plan.size();}
    public int groups(){return (int)plan.values().stream().map(Addition::group).distinct().count();}
    public Map<String,Long> categoryGroups(){
        Map<String,Set<String>> m=new LinkedHashMap<>();
        for(Addition a:plan.values())m.computeIfAbsent(a.category(),k->new HashSet<>()).add(a.group());
        Map<String,Long> out=new LinkedHashMap<>();m.forEach((k,v)->out.put(k,(long)v.size()));return out;
    }
    public int get(int x,int y,int z){
        Addition a=plan.get(new Point(x,y,z));return a==null?original.get(x,y,z):(a.material.id()<<4)|(a.material.data&15);
    }
    private void group(String category,int x,int z){this.category=category;this.group=category+"@"+x+","+z;}
    public boolean protectedLocation(Point p,boolean carpet){
        int x=p.x,y=p.y,z=p.z;
        if(y<=FLOOR+4&&Math.abs(x)<=4&&z>=11&&z<=19)return true;
        if(y<=FLOOR+4)for(int[] a:NPC)if(Math.abs(x-a[0])<=2&&Math.abs(z-a[1])<=2)return true;
        if(y<=FLOOR+5)for(HubLayout.Sign s:original.signs())
            if(Math.abs(x-s.x())<=3&&Math.abs(z-s.z())<=3)return true;
        if(y<=FLOOR+13&&Math.abs(x)>=20&&Math.abs(x)<=40&&Math.abs(z)>=21&&Math.abs(z)<=39)return true;
        if(y<=FLOOR+3){
            double d=Math.hypot(x,z);
            boolean axial=Math.abs(x)<=5||Math.abs(z)<=5,diagonal=Math.abs(Math.abs(x)-Math.abs(z))<=3;
            boolean ring=d>=17&&d<=20||d>=55&&d<=60;
            if(diagonal||ring||axial&&!carpet)return true;
        }
        return false;
    }
    private void put(int x,int y,int z,int id){put(x,y,z,id,0);}
    private void put(int x,int y,int z,int id,int data){
        Point p=new Point(x,y,z);
        if(Math.hypot(x,z)>72||y<=FLOOR||y>HubLayout.TOP)throw new IllegalArgumentException("Decoration out of playable bounds "+p);
        if(original.get(x,y,z)!=0)throw new IllegalArgumentException("Original block occupied "+p+" ("+group+")");
        if(protectedLocation(p,id==CARPET))throw new IllegalArgumentException("Protected arrival/kiosk/path "+p+" ("+group+")");
        Addition old=plan.get(p);
        if(old!=null&&!old.group.equals(group))throw new IllegalArgumentException("Overlapping decorations "+p+" "+old.group+" / "+group);
        plan.put(p,new Addition(p,new Material(id,data),group,category));
        int b=original.get(x,y-1,z);
        if(b!=0)anchors.put(new Point(x,y-1,z),new Material(b>>4,b&15));
        else if(y==FLOOR+1)throw new IllegalArgumentException("Missing original foundation "+p);
    }
    private void box(int x1,int y1,int z1,int x2,int y2,int z2,int id){
        for(int x=x1;x<=x2;x++)for(int z=z1;z<=z2;z++)for(int y=y1;y<=y2;y++)put(x,y,z,id);
    }
    private void build(){
        for(int sx:new int[]{-1,1})for(int sz:new int[]{-1,1}){
            fountain(sx*21,sz*45);
            garden(sx*45,sz*21);
            shrine(sx*62,sz*16);
            shrine(sx*16,sz*62);
            planter(sx*15,sz*25);
            planter(sx*25,sz*15);
            bench(sx*28,sz*44,false,sz);
            bench(sx*44,sz*28,true,sx);
            streetLamp(sx*56,sz*30);
            streetLamp(sx*30,sz*56);
            roofFinial(sx*30,sz*30);
            flag(sx*46,sz*46,-sx);
        }
        for(int sx:new int[]{-1,1})flag(sx*57,0,-sx);
        for(int sign:new int[]{-1,1}){
            arch(sign*22,0,true);
            arch(0,sign*22,false);
            runner(sign,true);
            runner(sign,false);
        }
    }
    private void fountain(int cx,int cz){
        group("Фонтаны",cx,cz);
        // Colored glass/sea-lantern sculpture: no fluid, no container, no updates to existing terrain.
        for(int dx=-4;dx<=4;dx++)for(int dz=-4;dz<=4;dz++){
            int d2=dx*dx+dz*dz;
            if(d2>17)continue;
            put(cx+dx,FLOOR+1,cz+dz,d2>=11?DARK:PRISMARINE);
            if(d2>=11)put(cx+dx,FLOOR+2,cz+dz,(dx==0||dz==0)?GOLD:LIGHT);
            else put(cx+dx,FLOOR+2,cz+dz,(d2==4||d2==8)?LAMP:STAINED_GLASS,(d2==4||d2==8)?0:9);
        }
        for(int h=3;h<=8;h++)put(cx,FLOOR+h,cz,h==8?LAMP:h==7?GOLD:LIGHT);
        for(int dir:new int[]{-1,1}){
            for(int i=1;i<=3;i++){
                put(cx+dir*i,FLOOR+7-i,cz,STAINED_GLASS,9);
                put(cx,FLOOR+7-i,cz+dir*i,STAINED_GLASS,9);
            }
            put(cx+dir,FLOOR+8,cz,PURPLE);put(cx,FLOOR+8,cz+dir,PURPLE);
        }
        put(cx,FLOOR+9,cz,PURPLE);
    }
    private void garden(int cx,int cz){
        group("Цветущие сады",cx,cz);
        for(int dx=-4;dx<=4;dx++)for(int dz=-4;dz<=4;dz++){
            int d2=dx*dx+dz*dz;if(d2>17)continue;
            put(cx+dx,FLOOR+1,cz+dz,d2>=11?DARK:GRASS);
            if(d2>=11&&(dx==0||dz==0))put(cx+dx,FLOOR+2,cz+dz,LAMP);
            if(d2<11&&d2>1&&(dx+dz)%2==0)put(cx+dx,FLOOR+2,cz+dz,FLOWER,Math.floorMod(dx+dz,2)==0?1:0);
        }
        for(int y=FLOOR+2;y<=FLOOR+6;y++)put(cx,y,cz,CHERRY_LOG);
        for(int dx=-3;dx<=3;dx++)for(int dz=-3;dz<=3;dz++)for(int h=5;h<=9;h++)
            if(dx*dx+dz*dz+(h-7)*(h-7)<=11)put(cx+dx,FLOOR+h,cz+dz,CHERRY_LEAVES,3);
        for(int dx:new int[]{-2,2})for(int dz:new int[]{-2,2}){
            put(cx+dx,FLOOR+2,cz+dz,FLOWERING_AZALEA);
        }
    }
    private void shrine(int cx,int cz){
        group("Кристальные святыни",cx,cz);
        for(int x=-2;x<=2;x++)for(int z=-2;z<=2;z++){
            if(x*x+z*z>6)continue;
            put(cx+x,FLOOR+1,cz+z,DARK);
            if(Math.abs(x)+Math.abs(z)==2)put(cx+x,FLOOR+2,cz+z,LAMP);
        }
        box(cx-1,FLOOR+2,cz-1,cx+1,FLOOR+2,cz+1,GOLD);
        put(cx,FLOOR+3,cz,LAMP);
        for(int h=4;h<=9;h++){
            int r=Math.min(2,Math.min(h-4,9-h));
            for(int dx=-r;dx<=r;dx++)for(int dz=-r;dz<=r;dz++)if(Math.abs(dx)+Math.abs(dz)<=r)
                put(cx+dx,FLOOR+h,cz+dz,dx==0&&dz==0&&h%2==0?DIAMOND_BLOCK:PURPLE);
        }
        for(int dx:new int[]{-2,2})for(int dz:new int[]{-2,2})put(cx+dx,FLOOR+1,cz+dz,LIGHT);
    }
    private void planter(int cx,int cz){
        group("Клумбы",cx,cz);
        for(int dx=-2;dx<=2;dx++)for(int dz=-2;dz<=2;dz++){
            boolean edge=Math.abs(dx)==2||Math.abs(dz)==2;
            put(cx+dx,FLOOR+1,cz+dz,edge?DARK:GRASS);
            if(edge&&(dx==0||dz==0))put(cx+dx,FLOOR+2,cz+dz,LAMP);
            else if(!edge&&(dx!=0||dz!=0))put(cx+dx,FLOOR+2,cz+dz,FLOWER,1);
        }
        put(cx,FLOOR+2,cz,CHERRY_LOG);
        for(int dx=-1;dx<=1;dx++)for(int dz=-1;dz<=1;dz++)put(cx+dx,FLOOR+3,cz+dz,CHERRY_LEAVES,3);
        put(cx,FLOOR+4,cz,CHERRY_LEAVES,3);
    }
    private void bench(int cx,int cz,boolean alongZ,int side){
        group("Скамейки",cx,cz);
        for(int i=-2;i<=2;i++){
            int x=cx+(alongZ?0:i),z=cz+(alongZ?i:0);
            put(x,FLOOR+1,z,i==0?DARK:QUARTZ_BLOCK);
            // Solid low decorative seat and dark backrest facing the garden, with room to walk around.
            int bx=x+(alongZ?side:0),bz=z+(alongZ?0:side);
            put(bx,FLOOR+1,bz,DARK);
            put(bx,FLOOR+2,bz,i==-2||i==2?GOLD:PURPUR_BLOCK);
        }
    }
    private void streetLamp(int cx,int cz){
        group("Фонари",cx,cz);
        put(cx,FLOOR+1,cz,DARK);put(cx,FLOOR+2,cz,GOLD);
        for(int y=FLOOR+3;y<=FLOOR+5;y++)put(cx,y,cz,LIGHT);
        put(cx,FLOOR+6,cz,LAMP);
        for(int dx:new int[]{-1,1}){put(cx+dx,FLOOR+6,cz,STAINED_GLASS,10);put(cx,FLOOR+6,cz+dx,STAINED_GLASS,10);}
        box(cx-1,FLOOR+7,cz-1,cx+1,FLOOR+7,cz+1,PURPUR_BLOCK);
        put(cx,FLOOR+8,cz,GOLD);
    }
    private void roofFinial(int cx,int cz){
        group("Шпили павильонов",cx,cz);
        box(cx-1,FLOOR+14,cz-1,cx+1,FLOOR+14,cz+1,GOLD);
        put(cx,FLOOR+15,cz,LAMP);put(cx,FLOOR+16,cz,LIGHT);
        put(cx,FLOOR+17,cz,PURPLE);put(cx,FLOOR+18,cz,DIAMOND_BLOCK);put(cx,FLOOR+19,cz,GOLD);
        for(int d:new int[]{-1,1}){put(cx+d,FLOOR+17,cz,PURPLE);put(cx,FLOOR+17,cz+d,PURPLE);}
    }
    private void flag(int cx,int cz,int dir){
        group("Флаги башен",cx,cz);
        for(int y=FLOOR+22;y<=FLOOR+30;y++)put(cx,y,cz,y==FLOOR+30?LAMP:GOLD);
        for(int i=1;i<=6;i++){
            int low=FLOOR+26+(i>=5?1:0),high=FLOOR+29-(i>=5?1:0);
            for(int y=low;y<=high;y++){
                boolean trim=y==low||y==high||i==6;
                put(cx+dir*i,y,cz,WOOL,trim?4:10);
            }
        }
        put(cx+dir*3,FLOOR+27,cz,WOOL,4);
    }
    private void arch(int cx,int cz,boolean alongX){
        group("Арки аллей",cx,cz);
        for(int side:new int[]{-1,1}){
            int x=cx+(alongX?0:side*7),z=cz+(alongX?side*7:0);
            for(int d=-1;d<=1;d++){
                put(x+(alongX?0:d),FLOOR+1,z+(alongX?d:0),DARK);
            }
            for(int h=2;h<=9;h++)put(x,FLOOR+h,z,h==8?GOLD:LIGHT);
            put(x,FLOOR+10,z,LAMP);
            for(int i=0;i<=6;i++){
                int across=7-i,h=10+i/2;
                int xx=cx+(alongX?0:side*across),zz=cz+(alongX?side*across:0);
                put(xx,FLOOR+h,zz,PURPLE);
                put(xx,FLOOR+h+1,zz,(i%2==0)?GOLD:PURPLE);
            }
        }
        put(cx,FLOOR+13,cz,LAMP);
        put(cx,FLOOR+14,cz,PURPLE);
        put(cx,FLOOR+15,cz,DIAMOND_BLOCK);
    }
    private void runner(int sign,boolean alongX){
        group("Ковровый орнамент",alongX?sign*40:0,alongX?0:sign*40);
        int end=alongX?51:45;
        for(int distance=30;distance<=end;distance++)for(int side:new int[]{-1,1}){
            int x=alongX?sign*distance:side*4,z=alongX?side*4:sign*distance;
            put(x,FLOOR+1,z,CARPET,distance%4==0?4:10);
        }
    }
}
