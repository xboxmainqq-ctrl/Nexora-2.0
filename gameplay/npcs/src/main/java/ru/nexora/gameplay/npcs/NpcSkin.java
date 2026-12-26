package ru.nexora.gameplay.npcs;

import cn.nukkit.entity.data.Skin;
import cn.nukkit.nbt.tag.CompoundTag;
import java.nio.charset.StandardCharsets;

/** Original 64x64 standard-body skin atlas; no resource downloads or player skins. */
final class NpcSkin {
    private final byte[] rgba=new byte[64*64*4];

    static CompoundTag create(Station s) {
        NpcSkin p=new NpcSkin();
        int leather=0x343646,boot=0x202431,glove=0x352e40;
        int primary=s.primary(),accent=s.accent(),skin=s.complexion(),hair=s.hair();
        p.cube(0,0,8,8,8,skin);
        p.rect(8,0,8,8,hair); // head top
        p.rect(24,8,8,8,hair); // head back
        p.rect(0,8,8,3,hair);p.rect(16,8,8,3,hair); // side hair
        p.rect(8,8,8,2,hair);p.rect(8,10,1,2,hair);p.rect(14,10,2,1,hair);
        p.rect(9,12,2,1,0xfaf5eb);p.rect(13,12,2,1,0xfaf5eb);
        p.pixel(10,12,0x305b74);p.pixel(13,12,0x305b74);
        p.pixel(11,14,shade(skin,.77));p.pixel(12,14,shade(skin,.77));
        // Original uniform: contrast piping, diagonal sash, luminous gem and belt.
        p.cube(16,16,8,12,4,primary);
        p.rect(20,20,8,1,accent);p.rect(20,30,8,2,leather);
        for(int i=0;i<7;i++)p.pixel(21+i,21+i,accent);
        p.rect(22,25,2,3,accent);
        p.rect(23,30,2,1,0xe0b55c);
        p.rect(32,20,8,2,accent);p.rect(35,24,2,5,accent);
        // Right and left arms, matching jacket shoulders and bright cuffs.
        for(int[] uv:new int[][]{{40,16},{32,48}}){
            int x=uv[0],y=uv[1];p.cube(x,y,4,12,4,primary);
            p.rect(x,y+5,16,1,accent);p.rect(x,y+13,16,1,accent);p.rect(x,y+14,16,2,glove);
        }
        // Trousers, reinforced boots and a narrow decorative stripe.
        for(int[] uv:new int[][]{{0,16},{16,48}}){
            int x=uv[0],y=uv[1];p.cube(x,y,4,12,4,leather);
            p.rect(x+4,y+4,1,6,shade(primary,.9));
            p.rect(x,y+13,16,3,boot);
            p.rect(x+4,y+12,4,1,accent);
        }
        return new CompoundTag("Skin")
            .putString("ModelId","NEXORA_NPC_"+s.id()+"_v1")
            .putByteArray("Data",p.rgba).putInt("SkinImageWidth",64).putInt("SkinImageHeight",64)
            .putString("GeometryName","geometry.humanoid.custom")
            .putByteArray("GeometryData",Skin.STEVE_GEOMETRY.getBytes(StandardCharsets.UTF_8))
            .putString("ArmSize","wide").putBoolean("IsTrustedSkin",true);
    }
    private void cube(int u,int v,int w,int h,int d,int color) {
        rect(u+d,v,w,d,shade(color,1.08));
        rect(u+d+w,v,w,d,shade(color,.74));
        rect(u,v+d,d,h,shade(color,.83));
        rect(u+d,v+d,w,h,color);
        rect(u+d+w,v+d,d,h,shade(color,.9));
        rect(u+d+w+d,v+d,w,h,shade(color,.86));
    }
    private void rect(int x,int y,int w,int h,int rgb){
        for(int i=x;i<x+w;i++)for(int j=y;j<y+h;j++)pixel(i,j,rgb);
    }
    private void pixel(int x,int y,int rgb){
        if(x<0||x>=64||y<0||y>=64)throw new IllegalArgumentException("Invalid skin UV");
        int a=(y*64+x)*4;
        rgba[a]=(byte)(rgb>>>16);rgba[a+1]=(byte)(rgb>>>8);rgba[a+2]=(byte)rgb;rgba[a+3]=(byte)255;
    }
    private static int shade(int rgb,double f){
        int r=Math.min(255,(int)(((rgb>>>16)&255)*f));
        int g=Math.min(255,(int)(((rgb>>>8)&255)*f));
        int b=Math.min(255,(int)((rgb&255)*f));
        return r<<16|g<<8|b;
    }
}
