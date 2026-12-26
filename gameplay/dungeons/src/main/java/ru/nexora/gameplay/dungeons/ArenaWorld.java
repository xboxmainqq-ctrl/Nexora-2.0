package ru.nexora.gameplay.dungeons;

import cn.nukkit.block.Block;
import cn.nukkit.command.CommandSender;
import cn.nukkit.level.*;
import cn.nukkit.level.format.generic.BaseFullChunk;
import cn.nukkit.level.format.leveldb.LevelDBProvider;
import cn.nukkit.plugin.PluginBase;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import static ru.nexora.gameplay.dungeons.ArenaLayout.*;

final class ArenaWorld {
    static final String WORLD="nexora_dungeon",MARKER="nexora-dungeon-layout-v1";
    private final PluginBase plugin;
    private final Path worldPath;
    private Level level;
    private boolean ready,building,owned;
    private int progress;
    private final List<CompletableFuture<Void>> writes=new ArrayList<>();
    private final List<Chunk> chunks=chunks();
    ArenaWorld(PluginBase plugin){this.plugin=plugin;worldPath=Path.of(plugin.getServer().getDataPath(),"worlds",WORLD);}
    boolean ready(){return ready&&level!=null;}
    boolean managed(Level l){return owned&&l!=null&&WORLD.equals(l.getFolderName())&&l!=plugin.getServer().getDefaultLevel();}
    boolean managed(Position p){return p!=null&&managed(p.getLevel());}
    Level level(){return level;}
    String status(){return ready()?"готова: "+COUNT+" арены":building?"строится "+progress+"/"+chunks.size():"не готова; dungeon build CONFIRM";}
    Location entry(int slot){return new Location(center(slot)+.5,FLOOR+1,10.5,180,0,level);}
    Position mobSpot(int slot,Spot spot){return new Position(center(slot)+spot.x()+.5,FLOOR+1,spot.z()+.5,level);}

    void open(){
        if(!Files.isRegularFile(worldPath.resolve(MARKER)))return;
        owned=true;
        try{
            if(plugin.getServer().getLevelByName(WORLD)==null&&!plugin.getServer().loadLevel(WORLD))throw new IOException("Cannot load dungeon world");
            level=plugin.getServer().getLevelByName(WORLD);
            validate();configure();ready=true;
        }catch(IOException|RuntimeException e){ready=false;plugin.getLogger().error("Dungeon world not ready; validation failed",e);}
    }
    void build(CommandSender sender){
        if(ready||building||Files.exists(worldPath)||plugin.getServer().getLevelByName(WORLD)!=null||plugin.getServer().isLevelGenerated(WORLD)){
            sender.sendMessage("§cМир уже существует. Перезапись запрещена.");return;
        }
        if(!plugin.getServer().getOnlinePlayers().isEmpty()){sender.sendMessage("§cСтроить можно только без игроков.");return;}
        try{
            if(!plugin.getServer().generateLevel(WORLD,202605L,cn.nukkit.level.generator.Void.class,new HashMap<>()))throw new IOException("Dungeon world generation refused");
            level=plugin.getServer().getLevelByName(WORLD);
            if(level==null||level==plugin.getServer().getDefaultLevel())throw new IOException("Dungeon must be an independent world");
            configure();progress=0;building=true;writes.clear();
            sender.sendMessage("§dNEXORA §7| Строится отдельная Крипта Пустоты: "+chunks.size()+" чанков; основной мир не затрагивается.");
            plugin.getServer().getScheduler().scheduleDelayedTask(plugin,()->step(sender),1);
        }catch(IOException|RuntimeException e){fail(sender,e);}
    }
    private void configure(){
        level.setSpawnLocation(entry(0));
        level.setTime(18000);
        GameRules rules=level.getGameRules();
        for(GameRule rule:List.of(GameRule.PVP,GameRule.DO_DAYLIGHT_CYCLE,GameRule.DO_WEATHER_CYCLE,
                GameRule.DO_MOB_SPAWNING,GameRule.DO_MOB_LOOT,GameRule.DO_ENTITY_DROPS,GameRule.DO_FIRE_TICK,GameRule.MOB_GRIEFING,
                GameRule.DO_TILE_DROPS,GameRule.TNT_EXPLODES,GameRule.RESPAWN_BLOCKS_EXPLODE,
                GameRule.PROJECTILES_CAN_BREAK_BLOCKS,GameRule.FALL_DAMAGE))
            rules.setGameRule(rule,false);
        rules.setGameRule(GameRule.KEEP_INVENTORY,true);rules.setGameRule(GameRule.RANDOM_TICK_SPEED,0);rules.setGameRule(GameRule.SPAWN_RADIUS,0);
    }
    private void validate()throws IOException{
        if(level==null||level==plugin.getServer().getDefaultLevel())throw new IOException("Independent dungeon world required");
        for(int slot=0;slot<COUNT;slot++){
            int cx=center(slot);
            for(Chunk c:chunks)if(Math.abs((c.x()<<4)-cx)<=RADIUS+16&&!level.loadChunk(c.x(),c.z(),false))throw new IOException("Missing saved arena chunk");
            if(level.getBlock(cx,FLOOR,10).getId()!=Block.SEA_LANTERN||!level.getBlock(cx,FLOOR+1,10).isAir()||!level.getBlock(cx,FLOOR+2,10).isAir()
                ||level.getBlock(cx+RADIUS,FLOOR+4,0).getId()==Block.AIR||level.getBlock(cx,TOP,0).getId()==Block.AIR)
                throw new IOException("Invalid floor/wall/ceiling in dungeon cell "+slot);
            for(Spot p:MOBS)if(level.getBlock(cx+p.x(),FLOOR,p.z()).isAir()||!level.getBlock(cx+p.x(),FLOOR+1,p.z()).isAir()||!level.getBlock(cx+p.x(),FLOOR+2,p.z()).isAir())
                throw new IOException("Obstructed mob spawn");
        }
    }
    private void step(CommandSender sender){
        if(!building)return;
        try{
            for(int count=0;count<2&&progress<chunks.size();count++,progress++){
                Chunk tile=chunks.get(progress);int cx=tile.x(),cz=tile.z();BaseFullChunk chunk=level.getChunk(cx,cz,true);
                for(int lx=0;lx<16;lx++)for(int lz=0;lz<16;lz++){
                    int x=(cx<<4)+lx,z=(cz<<4)+lz;chunk.setBiomeId(lx,lz,1);
                    for(int y=MIN_Y;y<=TOP;y++){int b=block(x,y,z);if(b!=0)chunk.setBlock(lx,y,lz,b>>4,b&15);}
                }
                chunk.setGenerated();chunk.setPopulated();chunk.recalculateHeightMap();
                chunk.populateSkyLight();chunk.populateBlockLight();chunk.setLightPopulated();chunk.setChanged();
                if(!(level.getProvider() instanceof LevelDBProvider provider))throw new IOException("Unexpected dungeon provider");
                writes.add(provider.saveChunkFuture(cx,cz,chunk));
            }
            if(progress<chunks.size()){plugin.getServer().getScheduler().scheduleDelayedTask(plugin,()->step(sender),1);return;}
            validate();if(!level.save(true))throw new IOException("Dungeon world save failed");
            finish(sender,CompletableFuture.allOf(writes.toArray(CompletableFuture<?>[]::new)));
        }catch(IOException|RuntimeException e){fail(sender,e);}
    }
    private void finish(CommandSender sender,CompletableFuture<Void> commits){
        if(!commits.isDone()){plugin.getServer().getScheduler().scheduleDelayedTask(plugin,()->finish(sender,commits),5);return;}
        try{
            commits.join();
            Files.writeString(worldPath.resolve(MARKER),"NEXORA dungeon layout v1\n",StandardOpenOption.CREATE_NEW);
            ready=true;owned=true;building=false;writes.clear();sender.sendMessage("§aКрипта Пустоты готова: "+COUNT+" отдельные арены. /dungeon");
        }catch(IOException|RuntimeException e){fail(sender,e);}
    }
    private void fail(CommandSender sender,Exception e){
        ready=false;building=false;writes.clear();plugin.getLogger().error("Dungeon build interrupted",e);
        sender.sendMessage("§cОшибка строительства. Незавершённый мир не активирован и не перезаписывается.");
    }
}
