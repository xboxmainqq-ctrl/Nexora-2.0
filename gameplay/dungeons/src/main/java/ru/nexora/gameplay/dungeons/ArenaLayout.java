package ru.nexora.gameplay.dungeons;

import cn.nukkit.block.BlockID;
import java.util.*;

final class ArenaLayout {
    static final int COUNT=4,FLOOR=64,TOP=73,RADIUS=16,SPACING=96,MIN_Y=63;
    record Chunk(int x,int z){}
    record Spot(int x,int z){}
    static int center(int slot){return slot*SPACING;}
    static final List<Spot> MOBS=List.of(new Spot(-9,-7),new Spot(0,-11),new Spot(9,-7),new Spot(-10,1),new Spot(10,1),new Spot(-8,9),new Spot(8,9),new Spot(0,-4));
    static List<Chunk> chunks(){
        List<Chunk> list=new ArrayList<>();
        for(int i=0;i<COUNT;i++)
            for(int cx=(center(i)-RADIUS)>>4;cx<=(center(i)+RADIUS)>>4;cx++)
                for(int cz=(-RADIUS)>>4;cz<=RADIUS>>4;cz++)list.add(new Chunk(cx,cz));
        return List.copyOf(list);
    }
    static int slotAt(double x,double z){
        for(int i=0;i<COUNT;i++)if(Math.abs(x-center(i))<RADIUS&&Math.abs(z)<RADIUS)return i;
        return -1;
    }
    static boolean inside(int slot,double x,double y,double z){
        return slot>=0&&slot<COUNT&&Math.abs(x-center(slot))<RADIUS-.15&&Math.abs(z)<RADIUS-.15&&y>FLOOR-2&&y<TOP+.5;
    }
    static int block(int x,int y,int z){
        if(y<MIN_Y||y>TOP)return 0;
        int local=x-center(Math.clamp((int)Math.round(x/(double)SPACING),0,COUNT-1));
        int a=Math.abs(local),b=Math.abs(z);
        if(a>RADIUS||b>RADIUS)return 0;
        if(y==MIN_Y)return BlockID.BEDROCK<<4;
        if(y==FLOOR){
            if((a==0&&b==0)||(a==2&&b==2)||a==12&&b==12||a==14&&b%4==0||b==14&&a%4==0||local==0&&z==10)
                return BlockID.SEA_LANTERN<<4;
            if(a==b&&a<=11||a==13||b==13)return BlockID.PURPUR_BLOCK<<4;
            if(a<=4&&b<=4)return BlockID.CHISELED_POLISHED_BLACKSTONE<<4;
            return ((a+b)%2==0?BlockID.POLISHED_BLACKSTONE_BRICKS:BlockID.DEEPSLATE_BRICKS)<<4;
        }
        if(a==RADIUS||b==RADIUS){
            int edge=a==RADIUS?b:a;
            if(y==FLOOR+1||y==TOP||edge==0||edge==8||edge==RADIUS)return BlockID.POLISHED_BLACKSTONE_BRICKS<<4;
            if(y==FLOOR+5&&edge%4==2)return BlockID.SEA_LANTERN<<4;
            if(edge%4==1||edge%4==2)return (BlockID.STAINED_GLASS<<4)|10;
            return BlockID.CRYING_OBSIDIAN<<4;
        }
        if(y==TOP)return ((a==0||b==0||a==8||b==8)?BlockID.PURPUR_BLOCK:BlockID.GLASS)<<4;
        if(a==b&&a==13&&y<=FLOOR+6){
            return (y==FLOOR+6?BlockID.SEA_LANTERN:y==FLOOR+5?BlockID.AMETHYST_BLOCK:BlockID.CHISELED_POLISHED_BLACKSTONE)<<4;
        }
        // Open combat floor, decorative pillars only in the outside corners.
        return 0;
    }
}
