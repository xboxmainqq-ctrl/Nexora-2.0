package ru.nexora.gameplay.arenaevents;
import cn.nukkit.block.BlockID;
import java.util.List;

/** 73x73 dedicated floating court. No terrain borrowing or copying. */
public final class ArenaLayout implements BlockID {
    public static final int R=36,MIN_Y=63,FLOOR=70,TOP=84;
    public record Pad(int x,int z,float yaw){}
    public record Pedestal(int x,int z){}
    public static final List<Pad> SPAWNS=List.of(new Pad(0,29,180),new Pad(0,-29,0),new Pad(29,0,90),new Pad(-29,0,270),
        new Pad(22,25,135),new Pad(-22,-25,-45),new Pad(-22,25,225),new Pad(22,-25,45));
    public static final List<Pedestal> PEDESTALS=List.of(new Pedestal(-23,-17),new Pedestal(-23,17),new Pedestal(23,-17),new Pedestal(23,17),
        new Pedestal(-21,0),new Pedestal(21,0),new Pedestal(0,-21),new Pedestal(0,21));
    private static final int SIZE=R*2+1;
    private final int[] blocks=new int[SIZE*SIZE*(TOP-MIN_Y+1)];
    public ArenaLayout(){build();}
    public int get(int x,int y,int z){return Math.abs(x)>R||Math.abs(z)>R||y<MIN_Y||y>TOP?0:blocks[index(x,y,z)];}
    private int index(int x,int y,int z){return ((x+R)*SIZE+z+R)*(TOP-MIN_Y+1)+y-MIN_Y;}
    private void b(int x,int y,int z,int id){blocks[index(x,y,z)]=id;}
    private void box(int x1,int y1,int z1,int x2,int y2,int z2,int id){
        for(int x=x1;x<=x2;x++)for(int z=z1;z<=z2;z++)for(int y=y1;y<=y2;y++)b(x,y,z,id);
    }
    private void build(){
        for(int x=-R;x<=R;x++)for(int z=-R;z<=R;z++){
            if(Math.abs(x)+Math.abs(z)>62)continue;
            int edge=Math.max(Math.abs(x),Math.abs(z));
            for(int y=FLOOR-(edge>30?2:6);y<FLOOR;y++)b(x,y,z,BLACKSTONE);
            boolean lane=Math.abs(x)<=3||Math.abs(z)<=3;
            int d2=x*x+z*z;
            int color=lane?QUARTZ_BRICKS:((Math.floorDiv(x,4)+Math.floorDiv(z,4))%2==0?POLISHED_BLACKSTONE_BRICKS:DEEPSLATE_TILES);
            if(lane&&(Math.abs(x)==3||Math.abs(z)==3))color=AMETHYST_BLOCK;
            if(d2<=16)color=GOLD_BLOCK;
            if(d2>16&&d2<=25)color=SEA_LANTERN;
            if(edge>=34||Math.abs(x)+Math.abs(z)>=60){color=CHISELED_POLISHED_BLACKSTONE;b(x,FLOOR+1,z,POLISHED_BLACKSTONE_BRICKS);b(x,FLOOR+2,z,BLACKSTONE_WALL);}
            b(x,FLOOR,z,color);
        }
        // Low obstacles divide approach lanes but never block paths or the central ring.
        for(int sx:new int[]{-1,1})for(int sz:new int[]{-1,1}){
            int x=sx*13,z=sz*13;
            box(x-3,FLOOR+1,z-1,x+3,FLOOR+2,z+1,POLISHED_BLACKSTONE_BRICKS);
            box(x-1,FLOOR+1,z-3,x+1,FLOOR+2,z+3,POLISHED_BLACKSTONE_BRICKS);
            b(x,FLOOR+3,z,SEA_LANTERN);
            int tx=sx*30,tz=sz*12;
            box(tx-1,FLOOR+1,tz-1,tx+1,FLOOR+6,tz+1,QUARTZ_BLOCK);
            box(tx-2,FLOOR+7,tz-2,tx+2,FLOOR+7,tz+2,AMETHYST_BLOCK);
            b(tx,FLOOR+8,tz,SEA_LANTERN);
        }
        // Permanent golden pedestals, real ender chest appears only for mystic round.
        for(Pedestal p:PEDESTALS){
            for(int x=p.x()-1;x<=p.x()+1;x++)for(int z=p.z()-1;z<=p.z()+1;z++)b(x,FLOOR,z,PRISMARINE);
            b(p.x(),FLOOR,p.z(),GOLD_BLOCK);b(p.x()-1,FLOOR,p.z(),SEA_LANTERN);b(p.x()+1,FLOOR,p.z(),SEA_LANTERN);
        }
        for(Pad pad:SPAWNS){
            for(int x=pad.x()-1;x<=pad.x()+1;x++)for(int z=pad.z()-1;z<=pad.z()+1;z++){
                b(x,FLOOR,z,QUARTZ_BLOCK);for(int y=FLOOR+1;y<=FLOOR+2;y++)b(x,y,z,AIR);
            }
            b(pad.x(),FLOOR,pad.z(),SEA_LANTERN);
        }
        // Center is unobstructed; stylized glowing sign on edge, visible from approaches.
        for(int y=FLOOR+5;y<=FLOOR+13;y++){
            int radius=Math.min(3,Math.min(y-FLOOR-5,FLOOR+13-y));
            for(int x=-radius;x<=radius;x++)for(int z=-radius;z<=radius;z++)if(Math.abs(x)+Math.abs(z)<=radius+1)
                b(x,y,z,x==0&&z==0?DIAMOND_BLOCK:AMETHYST_BLOCK);
        }
    }
    public int count(){int n=0;for(int a:blocks)if(a!=0)n++;return n;}
}
