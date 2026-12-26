package ru.nexora.gameplay.npcs;

import cn.nukkit.level.*;
import cn.nukkit.level.format.FullChunk;
import cn.nukkit.math.Vector3;
import java.util.HashSet;
import java.util.Set;

final class HubPins implements ChunkLoader {
    private record Chunk(int x,int z) {}
    private final Level level;
    private final int id;
    private final Set<Chunk> chunks=new HashSet<>();
    private boolean active=true;
    HubPins(Level level){this.level=level;this.id=Level.generateChunkLoaderId(this);}
    boolean pin(int x,int z){
        Chunk c=new Chunk(x,z);
        if(chunks.contains(c))return true;
        // Never allow the NPC plugin to generate chunks or write terrain.
        if(!level.loadChunk(x,z,false))return false;
        level.registerChunkLoader(this,x,z,false);chunks.add(c);return true;
    }
    void close(){
        active=false;
        for(Chunk c:chunks)try{level.unregisterChunkLoader(this,c.x,c.z);}catch(RuntimeException ignored){}
        chunks.clear();
    }
    @Override public int getLoaderId(){return id;}
    @Override public boolean isLoaderActive(){return active;}
    @Override public Position getPosition(){return new Position(.5,71,15.5,level);}
    @Override public double getX(){return .5;}
    @Override public double getZ(){return 15.5;}
    @Override public Level getLevel(){return level;}
    @Override public void onChunkChanged(FullChunk chunk){}
    @Override public void onChunkLoaded(FullChunk chunk){}
    @Override public void onChunkUnloaded(FullChunk chunk){}
    @Override public void onChunkPopulated(FullChunk chunk){}
    @Override public void onBlockChanged(Vector3 block){}
}
