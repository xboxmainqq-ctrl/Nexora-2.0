package ru.nexora.gameplay.spawn;

import cn.nukkit.block.BlockID;
import java.util.ArrayList;
import java.util.List;

/** Original 151-block-diameter floating citadel. Blueprint is independent of the live world. */
public final class HubLayout implements BlockID {
    public static final int R=75, MIN_Y=48, FLOOR=70, TOP=116, SPAWN_Z=15;
    private static final int SIZE=R*2+1;
    private final int[] blocks=new int[SIZE*SIZE*(TOP-MIN_Y+1)];
    public record Sign(int x,int y,int z,int rotation,String title,String command) {}
    private final List<Sign> signs=new ArrayList<>();
    private static final int DARK=POLISHED_BLACKSTONE_BRICKS, LIGHT=QUARTZ_BRICKS, PURPLE=AMETHYST_BLOCK, GOLD=GOLD_BLOCK;
    private static final int CYAN=DIAMOND_BLOCK, LAMP=SEA_LANTERN;
    public HubLayout(){build();}
    public int get(int x,int y,int z){
        if(Math.abs(x)>R||Math.abs(z)>R||y<MIN_Y||y>TOP)return 0;
        return blocks[index(x,y,z)];
    }
    private int index(int x,int y,int z){return ((x+R)*SIZE+z+R)*(TOP-MIN_Y+1)+y-MIN_Y;}
    private void b(int x,int y,int z,int id){b(x,y,z,id,0);}
    private void b(int x,int y,int z,int id,int meta){
        if(Math.abs(x)>R||Math.abs(z)>R||y<MIN_Y||y>TOP)throw new IllegalArgumentException("Blueprint out of bounds");
        blocks[index(x,y,z)]=(id<<4)|(meta&15);
    }
    public List<Sign> signs(){return List.copyOf(signs);}
    public int blockCount(){int n=0;for(int a:blocks)if(a!=0)n++;return n;}
    private void box(int x1,int y1,int z1,int x2,int y2,int z2,int id){
        for(int x=x1;x<=x2;x++)for(int z=z1;z<=z2;z++)for(int y=y1;y<=y2;y++)b(x,y,z,id);
    }
    private static int square(int x){return x*x;}
    private void build(){
        // Terraced floating island, sculpted underside and ring promenade.
        for(int x=-R;x<=R;x++)for(int z=-R;z<=R;z++){
            double d=Math.sqrt(square(x)+square(z));
            if(d>R)continue;
            int base=FLOOR-2-(int)((1-d/R)*13);
            for(int y=base;y<FLOOR;y++){
                int id=y==FLOOR-1?DARK:(y%4==0?DEEPSLATE_TILES:BLACKSTONE);
                b(x,y,z,id);
            }
            boolean road=Math.abs(x)<=5||Math.abs(z)<=5||Math.abs(Math.abs(x)-Math.abs(z))<=3;
            boolean ring=(d>=55&&d<=60)||(d>=17&&d<=20);
            int paving=(d<21||road||ring)?((Math.floorDiv(x,3)+Math.floorDiv(z,3))%2==0?LIGHT:STONE_BRICKS):DARK;
            if(road&&(Math.abs(x)==5||Math.abs(z)==5))paving=GOLD;
            if((d>=18&&d<=19)||(d>=59&&d<=60))paving=PURPLE;
            if(d>72)paving=CHISELED_POLISHED_BLACKSTONE;
            if((road||ring)&&Math.floorMod(x,8)==0&&Math.floorMod(z,8)==0)paving=LAMP;
            b(x,FLOOR,z,paving);
            if(d>72&&d<=74){
                b(x,FLOOR+1,z,DARK);
                b(x,FLOOR+2,z,(Math.floorMod(x+z,9)==0)?LAMP:BLACKSTONE_WALL);
            }
        }
        // Broad axial crystal plaza. Walkable central ring surrounds the protected obelisk.
        for(int x=-14;x<=14;x++)for(int z=-14;z<=14;z++){
            int d2=square(x)+square(z);
            if(d2>=square(8)&&d2<=square(12))b(x,FLOOR,z,(d2%7==0)?LAMP:QUARTZ_BLOCK);
            if(d2<=square(7)){
                b(x,FLOOR,z,PRISMARINE);
                if(d2>=square(5))b(x,FLOOR+1,z,LIGHT);
            }
        }
        box(-3,FLOOR+1,-3,3,FLOOR+2,3,DARK);
        box(-2,FLOOR+3,-2,2,FLOOR+4,2,GOLD);
        box(-1,FLOOR+5,-1,1,FLOOR+6,1,LAMP);
        // Floating faceted amethyst core with luminous cyan veins.
        for(int y=FLOOR+7;y<=FLOOR+32;y++){
            int radius=Math.max(0,Math.min(5,Math.min((y-FLOOR-6)/2,(FLOOR+34-y)/2)));
            for(int x=-radius;x<=radius;x++)for(int z=-radius;z<=radius;z++){
                if(Math.abs(x)+Math.abs(z)>radius+1)continue;
                int id=(Math.abs(x)+Math.abs(z)==radius+1)?PURPLE:((x==0||z==0)&&y%3==0?CYAN:STAINED_GLASS);
                if(id==STAINED_GLASS)b(x,y,z,id,10); else b(x,y,z,id);
            }
        }
        for(int sx:new int[]{-1,1})for(int sz:new int[]{-1,1}){
            pillar(sx*11,sz*11,10);
            // Paths, botanical planters, and lanterns spaced between four themed courts.
            pavilion(sx*30,sz*30,sx,sz);
            for(int i=38;i<=48;i+=10){
                planter(sx*i,sz*13);
                planter(sx*13,sz*i);
            }
        }
        // Grand north and south gates; east/west viewing terraces with towers.
        gate(-57,false,"СЛУЧАЙНО","rtp");
        gate(57,true,"В МИР ГРИФА","nexhub exit");
        for(int sx:new int[]{-1,1}) {
            tower(sx*57,0);
            for(int sz:new int[]{-1,1})tower(sx*46,sz*46);
        }
        // Pixel wordmark faces center from the northern gate.
        wordmark(-63,FLOOR+18);
        for(int n=-55;n<=55;n+=10)if(Math.abs(n)>20){
            pillar(n,8,5);pillar(n,-8,5);pillar(8,n,5);pillar(-8,n,5);
        }
        // Ensure unobstructed arrival pad and luminous compass.
        for(int x=-3;x<=3;x++)for(int z=SPAWN_Z-2;z<=SPAWN_Z+2;z++){
            b(x,FLOOR,z,(x==0||z==SPAWN_Z)?LAMP:LIGHT);
            for(int y=FLOOR+1;y<=FLOOR+3;y++)b(x,y,z,AIR);
        }
    }
    private void pillar(int x,int z,int h){
        box(x-1,FLOOR+1,z-1,x+1,FLOOR+1,z+1,DARK);
        for(int y=FLOOR+2;y<FLOOR+h;y++)b(x,y,z,(y==FLOOR+h-1)?GOLD:QUARTZ_BLOCK);
        b(x,FLOOR+h,z,LAMP);
        box(x-1,FLOOR+h+1,z-1,x+1,FLOOR+h+1,z+1,PURPUR_BLOCK);
    }
    private void planter(int x,int z){
        box(x-3,FLOOR+1,z-3,x+3,FLOOR+1,z+3,DARK);
        box(x-2,FLOOR+1,z-2,x+2,FLOOR+1,z+2,GRASS);
        for(int y=FLOOR+2;y<=FLOOR+6;y++)b(x,y,z,CHERRY_LOG);
        for(int dx=-3;dx<=3;dx++)for(int dz=-3;dz<=3;dz++)for(int dy=5;dy<=8;dy++)
            if(square(dx)+square(dz)+square(dy-6)<=10)b(x+dx,FLOOR+dy,z+dz,CHERRY_LEAVES,4);
        for(int dx:new int[]{-2,2})for(int dz:new int[]{-2,2})b(x+dx,FLOOR+2,z+dz,FLOWER,1);
    }
    private void pavilion(int cx,int cz,int sx,int sz){
        int theme=(sx==1&&sz==-1)?CYAN:(sx==-1&&sz==-1)?GOLD:(sx==1)?PURPLE:PRISMARINE;
        int x1=cx-10,x2=cx+10,z1=cz-9,z2=cz+9;
        for(int x=x1;x<=x2;x++)for(int z=z1;z<=z2;z++){
            b(x,FLOOR,z,((Math.abs(x-cx)==10||Math.abs(z-cz)==9)?theme:LIGHT));
            if((Math.abs(x-cx)==10||Math.abs(z-cz)==9)&&!(Math.abs(z-cz)==9&&Math.abs(x-cx)<6))
                b(x,FLOOR+1,z,DARK);
        }
        for(int dx:new int[]{-9,9})for(int dz:new int[]{-8,8})pillar(cx+dx,cz+dz,8);
        for(int r=0;r<=4;r++){
            int halfX=11-r*2,halfZ=10-r*2,roof=FLOOR+9+r;
            for(int x=cx-halfX;x<=cx+halfX;x++)for(int z=cz-halfZ;z<=cz+halfZ;z++){
                if(Math.abs(x-cx)==halfX||Math.abs(z-cz)==halfZ||r==4)b(x,roof,z,r==0?DARK:r==4?theme:PURPUR_BLOCK);
            }
        }
        // Stained lantern canopy, themed stalls facing the main avenue.
        for(int dx=-6;dx<=6;dx++)if(Math.floorMod(dx,3)==0){
            b(cx+dx,FLOOR+8,cz,LAMP);
            b(cx+dx,FLOOR+7,cz,theme);
        }
        String[] titles,cmds;
        if(sx==1&&sz==-1){titles=new String[]{"КВЕСТЫ","ФЕРМЕР"};cmds=new String[]{"quests","farmer"};}
        else if(sx==-1&&sz==-1){titles=new String[]{"МАГАЗИН","СКУПЩИК"};cmds=new String[]{"shop","sell"};}
        else if(sx==1){titles=new String[]{"КЕЙСЫ","ДОНАТ"};cmds=new String[]{"cases","donshop"};}
        else{titles=new String[]{"КИТЫ","МЕНЮ"};cmds=new String[]{"kit","menu"};}
        for(int i=0;i<2;i++){
            int x=cx+(i==0?-5:5),z=cz+sz*3;
            box(x-3,FLOOR+1,z-1,x+3,FLOOR+1,z+1,DARK);
            box(x-2,FLOOR+2,z,x+2,FLOOR+2,z,theme);
            sign(x,FLOOR+3,z,sz>0?8:0,titles[i],cmds[i]);
            for(int dx:new int[]{-2,2})b(x+dx,FLOOR+3,z,LAMP);
        }
        // Open back and front, no collision with axial paths.
    }
    private void gate(int z,boolean south,String title,String cmd){
        for(int x:new int[]{-7,7}){
            box(x-2,FLOOR+1,z-2,x+2,FLOOR+2,z+2,DARK);
            box(x-1,FLOOR+3,z-1,x+1,FLOOR+13,z+1,LIGHT);
            b(x,FLOOR+14,z,LAMP);
        }
        for(int i=0;i<=6;i++){
            int y=FLOOR+13+i/2;int x=7-i;
            for(int sx:new int[]{-1,1})box(sx*x-1,y,z-1,sx*x+1,y+1,z+1,i%2==0?PURPLE:GOLD);
        }
        for(int x=-4;x<=4;x++)b(x,FLOOR,z,CYAN);
        int signZ=z+(south?-5:5);
        box(-3,FLOOR+1,signZ,3,FLOOR+1,signZ,DARK);
        sign(0,FLOOR+2,signZ,south?8:0,title,cmd);
        b(-3,FLOOR+2,signZ,LAMP);b(3,FLOOR+2,signZ,LAMP);
    }
    private void tower(int x,int z){
        for(int dx=-4;dx<=4;dx++)for(int dz=-4;dz<=4;dz++){
            if(square(dx)+square(dz)>23)continue;
            b(x+dx,FLOOR,z+dz,DARK);
            if(square(dx)+square(dz)>=12)
                for(int y=FLOOR+1;y<=FLOOR+11;y++)
                    if(y< FLOOR+6||Math.abs(dx)<2||Math.abs(dz)<2)b(x+dx,y,z+dz,y%4==0?LIGHT:DARK);
        }
        for(int dx=-5;dx<=5;dx++)for(int dz=-5;dz<=5;dz++)if(square(dx)+square(dz)<=27){
            b(x+dx,FLOOR+12,z+dz,PURPUR_BLOCK);
            if(square(dx)+square(dz)>=18&&Math.floorMod(dx+dz,3)==0)b(x+dx,FLOOR+13,z+dz,LAMP);
        }
        for(int y=FLOOR+13;y<=FLOOR+21;y++)b(x,y,z,y==FLOOR+21?LAMP:QUARTZ_BLOCK);
        // Decorative circular lookout with openings.
    }
    private void sign(int x,int y,int z,int rotation,String title,String cmd){
        b(x,y,z,SIGN_POST,rotation);
        signs.add(new Sign(x,y,z,rotation,title,cmd));
    }
    private void wordmark(int z,int y){
        String[][] letters={
            {"10001","11001","10101","10011","10001"}, // N
            {"11111","10000","11110","10000","11111"}, // E
            {"10001","01010","00100","01010","10001"}, // X
            {"01110","10001","10001","10001","01110"}, // O
            {"11110","10001","11110","10100","10010"}, // R
            {"01110","10001","11111","10001","10001"} // A
        };
        int width=letters.length*6-1;
        box(-19,y-2,z,19,y-1,z,DARK);
        for(int i=0;i<letters.length;i++)for(int r=0;r<5;r++)for(int c=0;c<5;c++)
            if(letters[i][r].charAt(c)=='1')b(i*6+c-width/2,y+4-r,z,(r==0||r==4)?GOLD:LAMP);
    }
}
