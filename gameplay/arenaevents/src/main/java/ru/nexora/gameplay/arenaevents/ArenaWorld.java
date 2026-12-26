package ru.nexora.gameplay.arenaevents;

import cn.nukkit.block.Block;
import cn.nukkit.blockentity.BlockEntity;
import cn.nukkit.blockentity.BlockEntityEnderChest;
import cn.nukkit.command.CommandSender;
import cn.nukkit.level.*;
import cn.nukkit.level.format.generic.BaseFullChunk;
import cn.nukkit.level.format.leveldb.LevelDBProvider;
import cn.nukkit.math.Vector3;
import cn.nukkit.plugin.PluginBase;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import static ru.nexora.gameplay.arenaevents.ArenaLayout.*;

final class ArenaWorld {
    static final String WORLD="nexora_event_arena",MARKER="nexora-event-arena-v1",TAG="NEXORA_MYSTIC_EVENT";
    private static final int LOW=(-R)>>4,HIGH=R>>4,WIDTH=HIGH-LOW+1,TOTAL=WIDTH*WIDTH;
    private final PluginBase plugin;
    private final Path path;
    private final List<CompletableFuture<Void>> writes=new ArrayList<>();
    private Level level;
    private ArenaLayout layout;
    private int cursor;
    private boolean ready,building;
    private Pedestal current;
    ArenaWorld(PluginBase plugin){this.plugin=plugin;this.path=Path.of(plugin.getServer().getDataPath(),"worlds",WORLD);}
    Level level(){return level;}
    boolean ready(){return ready&&level!=null;}
    String status(){return ready()?"готова":building?"строится "+cursor+"/"+TOTAL:"не готова";}
    boolean managed(Position pos){return pos!=null&&level!=null&&pos.getLevel()==level&&level!=plugin.getServer().getDefaultLevel();}
    void load(){
        if(!Files.isRegularFile(path.resolve(MARKER)))return;
        try{
            if(plugin.getServer().getLevelByName(WORLD)==null&&!plugin.getServer().loadLevel(WORLD))throw new IOException("Cannot load arena");
            level=plugin.getServer().getLevelByName(WORLD);
            if(level==null||level==plugin.getServer().getDefaultLevel())throw new IOException("Independent arena required");
            configure();clearOwnedChests();validate();ready=true;
            plugin.getLogger().info("NEXORA physical arena loaded");
        }catch(IOException|RuntimeException e){plugin.getLogger().error("Arena validation failed; not activated",e);}
    }
    void configure(){
        level.setSpawnLocation(spawn(0));
        level.setTime(5500);
        GameRules rules=level.getGameRules();
        for(GameRule r:List.of(GameRule.PVP,GameRule.DO_DAYLIGHT_CYCLE,GameRule.DO_WEATHER_CYCLE,
                GameRule.DO_MOB_SPAWNING,GameRule.DO_MOB_LOOT,GameRule.DO_FIRE_TICK,GameRule.MOB_GRIEFING,
                GameRule.DO_TILE_DROPS,GameRule.DO_ENTITY_DROPS,GameRule.TNT_EXPLODES,GameRule.RESPAWN_BLOCKS_EXPLODE,
                GameRule.PROJECTILES_CAN_BREAK_BLOCKS,GameRule.FALL_DAMAGE,GameRule.FIRE_DAMAGE,GameRule.DROWNING_DAMAGE,
                GameRule.COMMAND_BLOCKS_ENABLED))rules.setGameRule(r,false);
        rules.setGameRule(GameRule.KEEP_INVENTORY,true);
        rules.setGameRule(GameRule.RANDOM_TICK_SPEED,0);rules.setGameRule(GameRule.SPAWN_RADIUS,0);
    }
    void capturePvp(boolean enabled){if(level!=null&&level!=plugin.getServer().getDefaultLevel())level.getGameRules().setGameRule(GameRule.PVP,enabled);}
    Location spawn(int slot){
        Pad p=SPAWNS.get(Math.floorMod(slot,SPAWNS.size()));
        return new Location(p.x()+.5,FLOOR+1,p.z()+.5,p.yaw(),0,level);
    }
    boolean outside(Position p){return p.y<FLOOR-2||p.y>FLOOR+12||Math.abs(p.x)>34||Math.abs(p.z)>34||Math.abs(p.x)+Math.abs(p.z)>60;}
    boolean inCapture(Position p){return managed(p)&&p.y>=FLOOR+.8&&p.y<=FLOOR+3&&Math.pow(p.x-.5,2)+Math.pow(p.z-.5,2)<=16;}
    void build(CommandSender sender){
        if(ready||building||Files.exists(path)||plugin.getServer().getLevelByName(WORLD)!=null||plugin.getServer().isLevelGenerated(WORLD)){
            sender.sendMessage("§cАрена уже существует/создаётся; перезапись запрещена.");return;
        }
        if(!plugin.getServer().getOnlinePlayers().isEmpty()){sender.sendMessage("§cПостройка только на пустом сервере.");return;}
        try{
            layout=new ArenaLayout();
            if(!plugin.getServer().generateLevel(WORLD,202605L,cn.nukkit.level.generator.Void.class,new HashMap<>()))
                throw new IOException("World generator refused");
            level=plugin.getServer().getLevelByName(WORLD);
            if(level==null||level==plugin.getServer().getDefaultLevel())throw new IOException("Independent arena required");
            configure();building=true;cursor=0;writes.clear();
            sender.sendMessage("§dNEXORA §7» Создаётся отдельная арена: "+TOTAL+" чанков. Основной мир не изменяется.");
            plugin.getServer().getScheduler().scheduleDelayedTask(plugin,()->buildStep(sender),1);
        }catch(IOException|RuntimeException e){fail(sender,e);}
    }
    private void buildStep(CommandSender sender){
        try{
            for(int c=0;c<2&&cursor<TOTAL;c++,cursor++){
                int cx=LOW+cursor/WIDTH,cz=LOW+cursor%WIDTH;
                BaseFullChunk chunk=level.getChunk(cx,cz,true);
                for(int lx=0;lx<16;lx++)for(int lz=0;lz<16;lz++){
                    int x=(cx<<4)+lx,z=(cz<<4)+lz;chunk.setBiomeId(lx,lz,1);
                    for(int y=MIN_Y;y<=TOP;y++){int b=layout.get(x,y,z);if(b!=0)chunk.setBlock(lx,y,lz,b,0);}
                }
                chunk.setGenerated();chunk.setPopulated();chunk.recalculateHeightMap();
                chunk.populateSkyLight();chunk.populateBlockLight();chunk.setLightPopulated();chunk.setChanged();
                if(!(level.getProvider() instanceof LevelDBProvider provider))throw new IOException("Unexpected arena provider");
                writes.add(provider.saveChunkFuture(cx,cz,chunk));
            }
            if(cursor<TOTAL){plugin.getServer().getScheduler().scheduleDelayedTask(plugin,()->buildStep(sender),1);return;}
            validate();if(!level.save(true))throw new IOException("Arena save failed");
            complete(sender,CompletableFuture.allOf(writes.toArray(new CompletableFuture<?>[0])));
        }catch(IOException|RuntimeException e){fail(sender,e);}
    }
    private void complete(CommandSender sender,CompletableFuture<Void> commits){
        if(!commits.isDone()){plugin.getServer().getScheduler().scheduleDelayedTask(plugin,()->complete(sender,commits),5);return;}
        try{
            commits.join();
            Files.writeString(path.resolve(MARKER),"NEXORA arena layout v1\n",StandardOpenOption.CREATE_NEW);
            ready=true;building=false;writes.clear();
            sender.sendMessage("§aАрена готова: "+layout.count()+" блоков, 8 точек появления, 8 пьедесталов. /arenaeventadmin check");
        }catch(IOException|RuntimeException e){fail(sender,e);}
    }
    private void fail(CommandSender sender,Exception e){
        building=false;ready=false;writes.clear();capturePvp(false);
        plugin.getLogger().error("Arena build failed; incomplete arena not activated",e);
        sender.sendMessage("§cСтроительство прервано. Существующие миры не перезаписывались.");
    }
    private void validate()throws IOException{
        if(!level.loadChunk(0,0,false)||level.getBlock(0,FLOOR,0).getId()!=Block.GOLD_BLOCK)
            throw new IOException("Missing capture floor");
        for(Pad p:SPAWNS){
            if(!level.loadChunk(p.x()>>4,p.z()>>4,false)||
                level.getBlock(p.x(),FLOOR,p.z()).getId()!=Block.SEA_LANTERN||
                !level.getBlock(p.x(),FLOOR+1,p.z()).isAir()||!level.getBlock(p.x(),FLOOR+2,p.z()).isAir())
                throw new IOException("Missing spawn pad "+p);
        }
        for(Pedestal p:PEDESTALS){
            if(!level.loadChunk(p.x()>>4,p.z()>>4,false)||level.getBlock(p.x(),FLOOR,p.z()).getId()!=Block.GOLD_BLOCK||
                !level.getBlock(p.x(),FLOOR+1,p.z()).isAir())
                throw new IOException("Missing or occupied mystic pedestal "+p);
        }
    }
    private Vector3 pos(Pedestal p){return new Vector3(p.x(),FLOOR+1,p.z());}
    private boolean owned(Pedestal p){
        if(level.getBlock(p.x(),FLOOR+1,p.z()).getId()!=Block.ENDER_CHEST)return false;
        BlockEntity tile=level.getBlockEntity(pos(p));
        return tile instanceof BlockEntityEnderChest&&tile.namedTag!=null&&tile.namedTag.getBoolean(TAG);
    }
    private void clearOwnedChests(){
        if(level==null)return;
        for(Pedestal p:PEDESTALS){
            if(!level.loadChunk(p.x()>>4,p.z()>>4,false)||!owned(p))continue;
            BlockEntity tile=level.getBlockEntity(pos(p));if(tile!=null)tile.close();
            level.setBlock(pos(p),Block.get(Block.AIR),true,false);
        }
        current=null;
    }
    Pedestal placeMystic(){
        if(!ready()||current!=null)return null;
        List<Pedestal> choices=new ArrayList<>(PEDESTALS);Collections.shuffle(choices);
        for(Pedestal p:choices){
            if(!level.loadChunk(p.x()>>4,p.z()>>4,false)||level.getBlock(p.x(),FLOOR,p.z()).getId()!=Block.GOLD_BLOCK||
                !level.getBlock(p.x(),FLOOR+1,p.z()).isAir())continue;
            Vector3 at=pos(p);
            if(!level.setBlock(at,Block.get(Block.ENDER_CHEST,2),true,false))continue;
            try{
                BlockEntity tile=BlockEntity.createBlockEntity(BlockEntity.ENDER_CHEST,level.getChunk(p.x()>>4,p.z()>>4),
                    BlockEntity.getDefaultCompound(at,BlockEntity.ENDER_CHEST).putBoolean(TAG,true));
                if(!(tile instanceof BlockEntityEnderChest)||!owned(p))throw new IllegalStateException("Cannot create mystic chest tile");
                current=p;return p;
            }catch(RuntimeException e){
                BlockEntity tile=level.getBlockEntity(at);if(tile!=null)tile.close();
                level.setBlock(at,Block.get(Block.AIR),true,false);
                plugin.getLogger().error("Mystic chest placement failed",e);
            }
        }
        return null;
    }
    boolean chestAt(Block b){return current!=null&&managed(b)&&b.getFloorX()==current.x()&&b.getFloorZ()==current.z()&&b.getFloorY()==FLOOR+1&&owned(current);}
    void clearMystic(){if(level!=null)clearOwnedChests();}
    boolean diagnostic(){
        if(!ready()||current!=null)return false;
        Pedestal p=placeMystic();if(p==null)return false;
        boolean good=owned(p);clearMystic();
        return good&&level.getBlock(p.x(),FLOOR+1,p.z()).isAir();
    }
}
