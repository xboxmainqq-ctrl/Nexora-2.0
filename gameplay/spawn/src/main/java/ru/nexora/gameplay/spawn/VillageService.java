package ru.nexora.gameplay.spawn;

import cn.nukkit.Player;
import cn.nukkit.block.Block;
import cn.nukkit.command.CommandSender;
import cn.nukkit.entity.Entity;
import cn.nukkit.level.Level;
import cn.nukkit.level.format.generic.BaseFullChunk;
import cn.nukkit.level.format.leveldb.LevelDBProvider;
import cn.nukkit.level.format.leveldb.BlockStateMapping;
import cn.nukkit.math.Vector3;
import cn.nukkit.plugin.PluginBase;
import ru.nexora.nukkit.commands.SpawnData;
import ru.nexora.nukkit.commands.SpawnStorage;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import static ru.nexora.gameplay.spawn.HubDecoration.*;

/** Read-only preflight + bounded append-only writes, restricted to completed dedicated hub. */
final class VillageService {
    private static final String PREFIX="§5NEXORA §8» §r";
    private static final String MARKER="nexora-hub-village-v1";
    private record Chunk(int x,int z){}
    private record Scan(int present,int missing,int conflicts,List<String> details){}
    private final PluginBase plugin;
    private final Level hub;
    private final Path worldPath;
    private final SpawnStorage spawnStorage;
    private final HubLayout original;
    private final VillageLayout decor;
    private final Map<Chunk,List<Addition>> grouped=new LinkedHashMap<>();
    private boolean running;
    private int changed,cursor;
    private List<Chunk> work=List.of();
    private final List<CompletableFuture<Void>> writes=new ArrayList<>();

    VillageService(PluginBase plugin,Level hub,Path worldPath,SpawnStorage storage,HubLayout original){
        this.plugin=plugin;this.hub=hub;this.worldPath=worldPath;this.spawnStorage=storage;this.original=original;
        decor=new VillageLayout(original);
        for(Addition a:decor.additions())grouped.computeIfAbsent(chunk(a.point()),k->new ArrayList<>()).add(a);
    }
    boolean busy(){return running;}
    private Chunk chunk(Point p){return new Chunk(p.x()>>4,p.z()>>4);}
    private Point point(int x,int y,int z){return new Point(x,y,z);}
    private boolean validHub(){
        return hub!=null&&hub!=plugin.getServer().getDefaultLevel()&&hub==plugin.getServer().getLevelByName(SpawnPlugin.WORLD)&&
               SpawnPlugin.WORLD.equals(hub.getFolderName())&&Files.isRegularFile(worldPath.resolve("nexora-hub-layout-v1"))&&Files.isRegularFile(worldPath.resolve("nexora-hub-decor-v1"))&&Files.isRegularFile(worldPath.resolve("nexora-hub-cases-v1"));
    }
    private BaseFullChunk load(Chunk c)throws IOException{
        if(!hub.loadChunk(c.x,c.z,false))throw new IOException("Missing existing hub chunk "+c);
        BaseFullChunk ch=hub.getChunkIfLoaded(c.x,c.z);
        if(ch==null||!ch.isGenerated()||!ch.isPopulated())throw new IOException("Unfinished existing chunk "+c);
        return ch;
    }
    private Material actual(BaseFullChunk c,Point p){
        return new Material(c.getBlockId(p.x()&15,p.y(),p.z()&15),c.getBlockData(p.x()&15,p.y(),p.z()&15));
    }
    private Material source(Point p){int b=original.get(p.x(),p.y(),p.z());return new Material(b>>4,b&15);}
    private boolean targetClear(BaseFullChunk c,Point p){
        // No hidden waterlogged layer or block entity at a position, even if primary layer is air.
        return c.getBlockId(p.x()&15,p.y(),p.z()&15,1)==Block.AIR&&
                hub.getBlockEntity(new Vector3(p.x(),p.y(),p.z()))==null;
    }
    private static String show(Point p){return p.x()+" "+p.y()+" "+p.z();}
    private static final class Issues {
        int count;final List<String> examples=new ArrayList<>();
        void add(String line){count++;if(examples.size()<12)examples.add(line);}
    }
    private void reserved(Issues issues,Map<Chunk,BaseFullChunk> chunks)throws IOException{
        // Check the exact original player arrival pad, including all headroom.
        for(int x=-3;x<=3;x++)for(int z=HubLayout.SPAWN_Z-2;z<=HubLayout.SPAWN_Z+2;z++)for(int y=FLOOR;y<=FLOOR+3;y++){
            Point p=point(x,y,z);BaseFullChunk c=chunks.get(chunk(p));if(c==null)c=load(chunk(p));
            if(!actual(c,p).equals(source(p)))issues.add("Точка входа изменена: "+show(p));
        }
        // NPC standing/headroom coordinates are never modified, even if plugin is temporarily absent.
        for(Point p:protectedNpcFeet()){
            BaseFullChunk c=chunks.get(chunk(p));if(c==null)c=load(chunk(p));
            for(int y=FLOOR;y<=FLOOR+2;y++){
                Point q=point(p.x(),y,p.z());
                if(!actual(c,q).equals(source(q)))issues.add("Площадка NPC изменена: "+show(q));
            }
        }
        // Also preserve actual configured /spawn and any currently loaded non-player entities.
        SpawnData configured=spawnStorage.load().orElse(null);
        if(configured!=null&&configured.world().equals(SpawnPlugin.WORLD)){
            for(Addition a:decor.additions()){
                Point p=a.point();
                if(Math.abs(p.x()+.5-configured.x())<=3.5&&Math.abs(p.z()+.5-configured.z())<=3.5&&
                   p.y()>=Math.floor(configured.y())-1&&p.y()<=Math.floor(configured.y())+4)
                    issues.add("Зона установленного /spawn: "+show(p));
            }
        }
        for(Entity e:hub.getEntities()){
            if(e instanceof Player||e.isClosed()||!e.isAlive())continue;
            for(Addition a:decor.additions()){
                Point p=a.point();
                if(Math.abs(p.x()+.5-e.x)<=2.5&&Math.abs(p.z()+.5-e.z)<=2.5&&p.y()>=e.getFloorY()-1&&p.y()<=e.getFloorY()+3)
                    issues.add("Зона существующей сущности: "+show(p));
            }
        }
    }
    private Scan scan()throws IOException{
        if(!validHub())throw new IOException("Only completed independent nexora_hub is supported");
        if(!(hub.getProvider() instanceof LevelDBProvider))throw new IOException("Unexpected hub provider");
        Map<Chunk,BaseFullChunk> loaded=new HashMap<>();
        for(Chunk c:grouped.keySet())loaded.put(c,load(c));
        Issues issues=new Issues();
        // Validate the actual LevelDB block-state mapping before any edits. Avoid silent
        // metadata substitutions (notably cherry leaves across MOT versions).
        Set<Material> checked=new HashSet<>();
        for(Addition a:decor.additions())if(checked.add(a.material())){
            Material m=a.material();
            var state=BlockStateMapping.get().getBlockStateFromFullId((m.id()<<Block.DATA_BITS)|m.data());
            if(state.getLegacyId()!=m.id()||state.getLegacyData()!=m.data())
                issues.add("Неподдерживаемое состояние "+m+" -> "+state.getLegacyId()+":"+state.getLegacyData());
        }
        reserved(issues,loaded);
        // Verify every prior decoration and case target, including canonical tile presence.
        for(Addition a:decor.decor.additions()){
            Point p=a.point(); BaseFullChunk c=loaded.get(chunk(p));if(c==null){c=load(chunk(p));loaded.put(chunk(p),c);}
            if(c==null||!actual(c,p).equals(a.material())||!targetClear(c,p))issues.add("Предыдущий декор изменён "+show(p));
        }
        for(CaseKioskLayout.Addition a:decor.cases.additions()){
            Point p=a.point(); BaseFullChunk c=loaded.get(chunk(p));if(c==null){c=load(chunk(p));loaded.put(chunk(p),c);}
            if(!actual(c,p).equals(a.material())||c.getBlockId(p.x()&15,p.y(),p.z()&15,1)!=Block.AIR||
                (hub.getBlockEntity(new Vector3(p.x(),p.y(),p.z()))!=null)!=a.tile())issues.add("Кейс изменён "+show(p));
        }
        for(var e:decor.anchors().entrySet()){
            Point p=e.getKey();BaseFullChunk ch=loaded.get(chunk(p));if(ch==null)ch=load(chunk(p));
            if(!actual(ch,p).equals(e.getValue()))issues.add("Изменена опора "+show(p)+": "+actual(ch,p)+" вместо "+e.getValue());
        }
        int present=0,missing=0;
        for(Addition a:decor.additions()){
            Point p=a.point();BaseFullChunk c=loaded.get(chunk(p));Material block=actual(c,p);
            if(!targetClear(c,p)){issues.add("Занята скрытая ячейка "+show(p));continue;}
            if(block.equals(a.material()))present++;
            else if(block.id()==Block.AIR)missing++;
            else issues.add("Чужой блок "+show(p)+": "+block+" ("+a.category()+")");
        }
        return new Scan(present,missing,issues.count,List.copyOf(issues.examples));
    }
    private void summary(CommandSender sender,Scan s){
        sender.sendMessage(PREFIX+"План 0.8: "+decor.count()+" новых блоков, "+decor.groups()+" объектов. Уже на месте: "+s.present+", свободно: "+s.missing+", конфликтов: "+s.conflicts+".");
        sender.sendMessage(PREFIX+"Объекты: "+decor.categoryGroups().entrySet().stream().map(e->e.getKey()+" ×"+e.getValue()).collect(java.util.stream.Collectors.joining(", ")));
        sender.sendMessage(PREFIX+"§7Сохраняются исходные блоки, точка входа 0.5 / 71 / 15.5, 17 площадок NPC, 10 вывесок и проходы.");
        for(String line:s.details)sender.sendMessage(PREFIX+"§c"+line);
    }
    void preview(CommandSender sender){
        if(running){sender.sendMessage(PREFIX+"§eДекорирование уже выполняется: "+cursor+"/"+work.size()+" чанков.");return;}
        try{summary(sender,scan());}
        catch(IOException|RuntimeException e){plugin.getLogger().error("Hub decoration preview refused",e);sender.sendMessage(PREFIX+"§cПроверка не выполнена: "+e.getMessage());}
    }
    void apply(CommandSender sender){
        if(running){sender.sendMessage(PREFIX+"§eДекорирование уже идёт.");return;}
        if(!plugin.getServer().getOnlinePlayers().isEmpty()){
            sender.sendMessage(PREFIX+"§cДекорирование только без игроков, чтобы никого не задеть.");return;
        }
        try{
            Scan s=scan();summary(sender,s);
            if(s.conflicts>0){sender.sendMessage(PREFIX+"§cПлан содержит конфликт: ничего не изменено.");return;}
            if(s.missing==0){sender.sendMessage(PREFIX+"§aВсе украшения уже на месте. Ничего не изменено.");return;}
            running=true;changed=0;cursor=0;writes.clear();work=List.copyOf(grouped.keySet());
            sender.sendMessage(PREFIX+"Добавляю только свободные блоки. Уже установленные остаются как есть.");
            plugin.getServer().getScheduler().scheduleDelayedTask(plugin,()->step(sender),1);
        }catch(IOException|RuntimeException e){fail(sender,e);}
    }
    private void step(CommandSender sender){
        try{
            if(!validHub())throw new IOException("Hub identity changed");
            if(!plugin.getServer().getOnlinePlayers().isEmpty())throw new IOException("Игрок подключился; безопасная пауза");
            for(int n=0;n<3&&cursor<work.size();n++,cursor++){
                Chunk k=work.get(cursor);BaseFullChunk c=load(k);
                // Recheck the whole chunk's targets before writing any; never overwrite a new block.
                for(Addition a:grouped.get(k)){
                    Point p=a.point();Material v=actual(c,p);
                    if(!targetClear(c,p)||v.id()!=Block.AIR&&!v.equals(a.material()))throw new IOException("New conflict at "+show(p));
                }
                boolean dirty=false;
                for(Addition a:grouped.get(k)){
                    Point p=a.point();if(actual(c,p).id()!=Block.AIR)continue;
                    Material m=a.material();
                    c.setBlock(p.x()&15,p.y(),p.z()&15,m.id(),m.data());
                    if(!actual(c,p).equals(m))throw new IOException("Block placement rejected at "+show(p));
                    dirty=true;changed++;
                }
                if(dirty){
                    c.recalculateHeightMap();c.populateSkyLight();c.populateBlockLight();c.setLightPopulated();c.setChanged();
                    if(!(hub.getProvider() instanceof LevelDBProvider provider))throw new IOException("Unexpected hub provider");
                    writes.add(provider.saveChunkFuture(k.x,k.z,c));
                }
            }
            if(cursor<work.size()){plugin.getServer().getScheduler().scheduleDelayedTask(plugin,()->step(sender),1);return;}
            complete(sender,CompletableFuture.allOf(writes.toArray(new CompletableFuture<?>[0])));
        }catch(IOException|RuntimeException e){fail(sender,e);}
    }
    private void complete(CommandSender sender,CompletableFuture<Void> commits){
        if(!commits.isDone()){plugin.getServer().getScheduler().scheduleDelayedTask(plugin,()->complete(sender,commits),5);return;}
        try{
            commits.join();
            Scan s=scan();
            if(s.conflicts!=0||s.missing!=0)throw new IOException("After-write verification found missing/conflicting blocks");
            if(!Files.exists(worldPath.resolve(MARKER)))Files.writeString(worldPath.resolve(MARKER),"NEXORA village overlay v1\n",StandardOpenOption.CREATE_NEW);
            running=false;writes.clear();
            sender.sendMessage(PREFIX+"§aДеревня 0.8 готов: добавлено "+changed+", проверено "+s.present+" блоков. Исходные блоки и точки входа не заменялись.");
        }catch(IOException|RuntimeException e){fail(sender,e);}
    }
    private void fail(CommandSender sender,Exception e){
        running=false;
        plugin.getLogger().error("Hub decoration stopped safely; no original blocks deliberately replaced",e);
        sender.sendMessage(PREFIX+"§cДекорирование остановлено: "+e.getMessage()+". Добавлено до "+changed+" новых блоков. Повторный план покажет остаток; существующие блоки не перезаписываются.");
    }
}
