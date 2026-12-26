package ru.nexora.gameplay.spawn;
import cn.nukkit.block.BlockID;
import java.util.*;
import static ru.nexora.gameplay.spawn.HubDecoration.*;

/** Append-only village expansion: four walk-in cottages, gardens, and golden arrows. */
final class VillageLayout implements BlockID {
    static final int ARRIVAL_X=55,ARRIVAL_Z=26;
    final HubDecoration decor;
    final CaseKioskLayout cases;
    final Map<Point,Addition> plan=new LinkedHashMap<>();
    final Map<Point,Material> anchors=new LinkedHashMap<>();
    final List<Point> homes=new ArrayList<>(), trees=new ArrayList<>(), arrows=new ArrayList<>();
    private String category, group;
    VillageLayout(HubLayout original){
        decor=new HubDecoration(original); cases=new CaseKioskLayout(decor);
        // Select closest safe, unobstructed locations on four outer landscape sectors.
        for(int[] p:new int[][]{{-59,-32},{-59,32},{59,-31},{30,59}})home(find(p[0],p[1],4,12));
        for(int[] p:new int[][]{{-19,-64},{19,-64},{-19,64},{12,63},{-62,-10},{-62,10},{62,-10},{42,-54}})tree(find(p[0],p[1],2,10));
        route();
    }
    Collection<Addition> additions(){return List.copyOf(plan.values());}
    Map<Point,Material> anchors(){return Collections.unmodifiableMap(anchors);}
    int count(){return plan.size();}
    int groups(){return homes.size()+trees.size()+arrows.size();}
    Map<String,Long> categoryGroups(){return Map.of("Домики",(long)homes.size(),"Деревья",(long)trees.size(),"Золотые указатели",(long)arrows.size());}
    int source(Point p){return cases.get(p.x(),p.y(),p.z());}
    private boolean free(Point p,boolean carpet){
        return p.y()>FLOOR&&p.y()<=HubLayout.TOP&&Math.hypot(p.x(),p.z())<=71&&source(p)==0&&!cases.protectedPoint(p)
            &&(!decor.protectedLocation(p,carpet)||carpet&&p.x()>=40&&p.z()>=6&&p.z()<=23)&&!plan.containsKey(p)
            &&!(Math.abs(p.x()-ARRIVAL_X)<=1&&Math.abs(p.z()-ARRIVAL_Z)<=2&&p.y()<=FLOOR+3);
    }
    private Point find(int cx,int cz,int r,int height){
        Point best=null;int dist=Integer.MAX_VALUE;
        for(int x=cx-13;x<=cx+13;x++)for(int z=cz-13;z<=cz+13;z++){
            int d=(x-cx)*(x-cx)+(z-cz)*(z-cz);if(d>=dist)continue;
            boolean ok=true;
            for(int dx=-r;dx<=r&&ok;dx++)for(int dz=-r;dz<=r&&ok;dz++){
                if(cases.get(x+dx,FLOOR,z+dz)==0){ok=false;break;}
                for(int y=FLOOR+1;y<=FLOOR+height;y++)if(!free(new Point(x+dx,y,z+dz),false)){ok=false;break;}
            }
            if(ok){best=new Point(x,FLOOR+1,z);dist=d;}
        }
        if(best==null)throw new IllegalStateException("Нет места для "+cx+","+cz);
        return best;
    }
    private void start(String type,Point p){category=type;group=type+"@"+p.x()+","+p.z();}
    private void b(int x,int y,int z,int id){b(x,y,z,id,0);}
    private void b(int x,int y,int z,int id,int data){
        Point p=new Point(x,y,z);Addition old=plan.get(p);
        if(old==null&&!free(p,id==CARPET)||old!=null&&!old.group().equals(group))throw new IllegalArgumentException("Village target "+p);
        plan.put(p,new Addition(p,new Material(id,data),group,category));
        Point under=new Point(x,y-1,z);int material=source(under);
        if(material!=0)anchors.put(under,new Material(material>>4,material&15));
        else if(y==FLOOR+1)throw new IllegalStateException("No foundation "+p);
    }
    private void home(Point p){
        homes.add(p);start("Домики",p);int x=p.x(),z=p.z(),f=FLOOR;
        // A 7×7 quartz-and-dark-stone shell, walk-through front, glazed windows, tiered amethyst roof.
        for(int dx=-3;dx<=3;dx++)for(int dz=-3;dz<=3;dz++){
            b(x+dx,f+1,z+dz,Math.abs(dx)==3||Math.abs(dz)==3?POLISHED_BLACKSTONE_BRICKS:QUARTZ_BRICKS);
            for(int h=2;h<=6;h++){
                if(Math.abs(dx)!=3&&Math.abs(dz)!=3)continue;
                if(dz==3&&Math.abs(dx)<=1&&h<=4)continue; // open three-wide entrance
                boolean pillar=Math.abs(dx)==3&&Math.abs(dz)==3;
                boolean window=!pillar&&h>=3&&h<=4&&((Math.abs(dx)==3&&Math.abs(dz)<=1)||(dz==-3&&Math.abs(dx)<=1));
                b(x+dx,f+h,z+dz,pillar?POLISHED_BLACKSTONE_BRICKS:window?STAINED_GLASS:h==6?GOLD_BLOCK:QUARTZ_BRICKS,window?10:0);
            }
        }
        for(int dx=-4;dx<=4;dx++)for(int dz=-4;dz<=4;dz++){
            int h=7+(4-Math.abs(dx));
            b(x+dx,f+h,z+dz,Math.abs(dx)==4||Math.abs(dz)==4?PURPUR_BLOCK:AMETHYST_BLOCK);
            if(Math.abs(dz)==4&&Math.abs(dx)<4)for(int y=f+7;y<f+h;y++)b(x+dx,y,z+dz,QUARTZ_BRICKS);
        }
        for(int dz=-3;dz<=3;dz++)b(x,f+12,z+dz,dz==0?SEA_LANTERN:GOLD_BLOCK);
        b(x-2,f+2,z-2,SEA_LANTERN);b(x+2,f+2,z-2,SEA_LANTERN);
        for(int dz=-1;dz<=2;dz++)b(x,f+2,z+dz,CARPET,10);
        b(x-3,f+1,z+4,SEA_LANTERN);b(x+3,f+1,z+4,SEA_LANTERN);
    }
    private void tree(Point p){
        trees.add(p);start("Деревья",p);int x=p.x(),z=p.z();
        for(int dx=-2;dx<=2;dx++)for(int dz=-2;dz<=2;dz++)if(dx*dx+dz*dz<=5)
            b(x+dx,FLOOR+1,z+dz,Math.abs(dx)+Math.abs(dz)>1?POLISHED_BLACKSTONE_BRICKS:GRASS);
        for(int h=2;h<=6;h++)b(x,FLOOR+h,z,CHERRY_LOG);
        for(int dx=-2;dx<=2;dx++)for(int dz=-2;dz<=2;dz++)for(int h=5;h<=9;h++)if(dx*dx+dz*dz+(h-7)*(h-7)<=7)
            b(x+dx,FLOOR+h,z+dz,CHERRY_LEAVES,3);
        for(int dir:new int[]{-1,1})b(x+dir,FLOOR+2,z,FLOWERING_AZALEA);
    }
    // Readable thin arrow on existing paths: footprint is three across by four long, no collision.
    private void arrow(int x,int z,int dx,int dz){
        Point p=new Point(x,FLOOR+1,z);
        int[][] shape={{-2,0},{-1,0},{0,0},{1,0},{0,-1},{0,1}};
        List<Point> cells=new ArrayList<>();
        for(int[] a:shape){Point q=new Point(x+a[0]*dx-a[1]*dz,FLOOR+1,z+a[0]*dz+a[1]*dx);
            if(!free(q,true)||cases.get(q.x(),FLOOR,q.z())==0)return;cells.add(q);}
        start("Золотые указатели",p);arrows.add(p);
        for(Point q:cells)b(q.x(),q.y(),q.z(),CARPET,4);
    }
    private void route(){
        // Main east axial boulevard, then follow east outer ring toward the case court.
        for(int x:new int[]{10,18,26,34,42,50})arrow(x,0,1,0);
        for(int z:new int[]{7,13,19,23})arrow(54,z,0,1);
        arrow(10,15,1,0);arrow(13,10,0,-1);arrow(11,5,0,-1);
        if(arrows.size()<4)throw new IllegalStateException("No visible route arrows");
    }
}
