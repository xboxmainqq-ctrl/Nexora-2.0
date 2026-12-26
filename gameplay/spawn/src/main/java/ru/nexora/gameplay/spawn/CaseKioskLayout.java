package ru.nexora.gameplay.spawn;

import cn.nukkit.block.BlockID;
import java.util.*;
import static ru.nexora.gameplay.spawn.HubDecoration.Point;
import static ru.nexora.gameplay.spawn.HubDecoration.Material;

/** Original 0.7 three-case court; all additions are air in both original and 0.6 blueprint. */
public final class CaseKioskLayout implements BlockID {
    public static final int FLOOR=HubLayout.FLOOR;
    private static final int DARK=POLISHED_BLACKSTONE_BRICKS,LIGHT=QUARTZ_BRICKS,LAMP=SEA_LANTERN,GOLD=GOLD_BLOCK;
    public record Kiosk(String id,String title,String action,int x,int z,int chestId,int carpetColor,int accent,int detail){
        Point chest(){return new Point(x,FLOOR+2,z);}
        Point sign(){return new Point(x-1,FLOOR+2,z+1);}
        boolean zone(double px,double py,double pz){
            // Exact colored approach: two columns x=57..58, three rows z-1..z+1.
            return px>=x-3&&px<x-1&&pz>=z-1&&pz<z+2&&py>=FLOOR+.8&&py<=FLOOR+3;
        }
        boolean protectedApproach(Point p){
            return p.x()>=x-3&&p.x()<x&&p.z()>=z-1&&p.z()<z+2&&p.y()>=FLOOR&&p.y()<=FLOOR+4;
        }
        String[] signText(){return new String[]{"§l§5NEXORA",title,"§7Подойди","§7Нажми кейс"};}
    }
    public static final List<Kiosk> KIOSKS=List.of(
        new Kiosk("privilege","ПРИВИЛЕГИИ","cases privilege",60,20,ENDER_CHEST,10,AMETHYST_BLOCK,GOLD),
        new Kiosk("money","МОНЕТЫ","cases money",60,26,CHEST,4,GOLD_BLOCK,QUARTZ_BRICKS),
        new Kiosk("nxcoins","NXCOINS","cases nxcoins",60,32,BARREL,9,DIAMOND_BLOCK,PRISMARINE)
    );
    public record Addition(Point point,Material material,Kiosk kiosk,boolean tile){}
    private final HubDecoration decor;
    private final Map<Point,Addition> plan=new LinkedHashMap<>();
    private final Map<Point,Material> anchors=new LinkedHashMap<>();
    public CaseKioskLayout(HubDecoration decor){this.decor=Objects.requireNonNull(decor);for(Kiosk k:KIOSKS)build(k);}
    public Collection<Addition> additions(){return List.copyOf(plan.values());}
    public Map<Point,Material> anchors(){return Collections.unmodifiableMap(anchors);}
    public Addition at(Point p){return plan.get(p);}
    public int count(){return plan.size();}
    public int get(int x,int y,int z){Addition a=plan.get(new Point(x,y,z));return a==null?decor.get(x,y,z):(a.material.id()<<4)|(a.material.data()&15);}
    public static Kiosk zoneAt(double x,double y,double z){for(Kiosk k:KIOSKS)if(k.zone(x,y,z))return k;return null;}
    public static Kiosk touchAt(Point p){for(Kiosk k:KIOSKS)if(k.chest().equals(p)||k.sign().equals(p))return k;return null;}
    public boolean protectedPoint(Point p){
        if(plan.containsKey(p))return true;
        for(Kiosk k:KIOSKS)if(k.protectedApproach(p)||p.x()>=k.x-1&&p.x()<=k.x+1&&Math.abs(p.z()-k.z)<=1&&p.y()>=FLOOR&&p.y()<=FLOOR+9)return true;
        return false;
    }
    private void put(Kiosk k,int x,int y,int z,int id,int meta,boolean tile){
        Point p=new Point(x,y,z);
        if(Math.hypot(x,z)>72||y<=FLOOR||y>HubLayout.TOP||decor.get(x,y,z)!=0||
                decor.protectedLocation(p,false))throw new IllegalArgumentException("Protected/occupied original case location "+p);
        Addition old=plan.get(p);
        if(old!=null&&old.kiosk()!=k)throw new IllegalArgumentException("Case kiosks overlap "+p);
        plan.put(p,new Addition(p,new Material(id,meta),k,tile));
        int b=decor.get(x,y-1,z);
        if(b!=0)anchors.put(new Point(x,y-1,z),new Material(b>>4,b&15));
        else if(y==FLOOR+1)throw new IllegalArgumentException("Missing case foundation "+p);
    }
    private void b(Kiosk k,int x,int y,int z,int id){put(k,x,y,z,id,0,false);}
    private void build(Kiosk k){
        // Raised 3x3 plinth, full chest model and clear front access.
        for(int dx=-1;dx<=1;dx++)for(int dz=-1;dz<=1;dz++){
            boolean corner=Math.abs(dx)==1&&Math.abs(dz)==1;
            b(k,k.x+dx,FLOOR+1,k.z+dz,corner?LAMP:dx==0&&dz==0?k.accent:DARK);
        }
        put(k,k.x,FLOOR+2,k.z,k.chestId,4,true);
        put(k,k.x-1,FLOOR+2,k.z+1,SIGN_POST,4,true);
        // Framed back columns and a different decorative silhouette for each case.
        for(int dz:new int[]{-1,1}){
            b(k,k.x+1,FLOOR+2,k.z+dz,k.accent);
            for(int y=FLOOR+3;y<=FLOOR+5;y++)b(k,k.x+1,y,k.z+dz,y==FLOOR+4?k.detail:LIGHT);
            b(k,k.x+1,FLOOR+6,k.z+dz,LAMP);
        }
        for(int dz=-1;dz<=1;dz++)b(k,k.x+1,FLOOR+7,k.z+dz,k.accent);
        switch(k.id){
            case "privilege" -> {
                b(k,k.x+1,FLOOR+8,k.z-1,GOLD);b(k,k.x+1,FLOOR+8,k.z+1,GOLD);
                b(k,k.x+1,FLOOR+8,k.z,GOLD);b(k,k.x+1,FLOOR+9,k.z,GOLD);
            }
            case "money" -> {
                for(int dz=-1;dz<=1;dz++)b(k,k.x+1,FLOOR+8,k.z+dz,GOLD);
                b(k,k.x+1,FLOOR+9,k.z,LAMP);
            }
            case "nxcoins" -> {
                b(k,k.x+1,FLOOR+8,k.z,DIAMOND_BLOCK);
                b(k,k.x+1,FLOOR+9,k.z,DIAMOND_BLOCK);
                b(k,k.x+1,FLOOR+8,k.z-1,PRISMARINE);b(k,k.x+1,FLOOR+8,k.z+1,PRISMARINE);
            }
        }
        for(int x=k.x-3;x<=k.x-2;x++)for(int z=k.z-1;z<=k.z+1;z++)
            put(k,x,FLOOR+1,z,CARPET,k.carpetColor, false);
    }
}
