package ru.nexora.gameplay.spawn;

import cn.nukkit.Player;
import cn.nukkit.block.Block;
import cn.nukkit.blockentity.*;
import cn.nukkit.command.CommandSender;
import cn.nukkit.entity.Entity;
import cn.nukkit.event.*;
import cn.nukkit.event.inventory.InventoryOpenEvent;
import cn.nukkit.event.inventory.InventoryCloseEvent;
import cn.nukkit.event.player.*;
import cn.nukkit.event.server.DataPacketReceiveEvent;
import cn.nukkit.inventory.InventoryHolder;
import cn.nukkit.level.Level;
import cn.nukkit.level.Position;
import cn.nukkit.level.format.generic.BaseFullChunk;
import cn.nukkit.level.format.leveldb.BlockStateMapping;
import cn.nukkit.level.format.leveldb.LevelDBProvider;
import cn.nukkit.math.Vector3;
import cn.nukkit.network.protocol.ContainerClosePacket;
import cn.nukkit.plugin.Plugin;
import cn.nukkit.plugin.PluginBase;
import cn.nukkit.utils.DyeColor;
import ru.nexora.gameplay.pvp.PvpPlugin;
import ru.nexora.gameplay.ui.ChestUI;
import ru.nexora.nukkit.commands.SpawnData;
import ru.nexora.nukkit.commands.SpawnStorage;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import static ru.nexora.gameplay.spawn.HubDecoration.Point;
import static ru.nexora.gameplay.spawn.HubDecoration.Material;
import static ru.nexora.gameplay.spawn.CaseKioskLayout.*;

/** Safe additive physical display cases with fixed per-player proximity/tap commands. */
final class CaseKioskService implements Listener {
    private static final String PREFIX="§5NEXORA §8» §r";
    private static final String MARKER="nexora-hub-cases-v1", TAG="NEXORA_CASE_KIOSK",ROLE="NEXORA_CASE_ROLE";
    private record Chunk(int x,int z){}
    private record Scan(int present,int missing,int tiles,int conflict,List<String> details){}
    private final PluginBase plugin;
    private final Level hub;
    private final Path worldPath;
    private final HubDecoration decor;
    private final CaseKioskLayout layout;
    private final HubLayout original;
    private final SpawnStorage storage;
    private final PvpPlugin pvp;
    private final Set<UUID> personalInventory=new HashSet<>();
    private final CaseGate gate=new CaseGate(2000);
    private final long origin=System.nanoTime();
    private boolean ready,applying;
    private int changed;

    CaseKioskService(PluginBase plugin,Level hub,Path worldPath,SpawnStorage storage,PvpPlugin pvp,HubLayout original){
        this.plugin=plugin;this.hub=hub;this.worldPath=worldPath;this.storage=storage;this.pvp=pvp;this.original=original;
        decor=new HubDecoration(original);layout=new CaseKioskLayout(decor);
        plugin.getServer().getPluginManager().registerEvents(this,plugin);
        if(Files.isRegularFile(worldPath.resolve(MARKER))){
            try{Scan s=scan();ready=s.conflict==0&&s.missing==0&&s.tiles==6;
                plugin.getLogger().info("NEXORA physical cases "+(ready?"ready 3/3":"incomplete or conflicting; menus disabled"));
            }catch(RuntimeException|IOException e){plugin.getLogger().error("Physical cases validation refused",e);}
        }
    }
    boolean busy(){return applying;}
    boolean installed(){return ready&&validHub()&&KIOSKS.stream().allMatch(this::liveCase);}
    private long now(){return (System.nanoTime()-origin)/1_000_000L;}
    private boolean validHub(){
        return hub!=null&&hub!=plugin.getServer().getDefaultLevel()&&hub==plugin.getServer().getLevelByName(SpawnPlugin.WORLD)&&
               SpawnPlugin.WORLD.equals(hub.getFolderName())&&Files.isRegularFile(worldPath.resolve("nexora-hub-layout-v1"))&&
               Files.isRegularFile(worldPath.resolve("nexora-hub-decor-v1"));
    }
    private boolean managed(Position p){return p!=null&&p.getLevel()==hub&&hub!=plugin.getServer().getDefaultLevel();}
    private Chunk chunk(Point p){return new Chunk(p.x()>>4,p.z()>>4);}
    private Point point(Position p){return new Point(p.getFloorX(),p.getFloorY(),p.getFloorZ());}
    private Vector3 vector(Point p){return new Vector3(p.x(),p.y(),p.z());}
    private static String show(Point p){return p.x()+" "+p.y()+" "+p.z();}
    private BaseFullChunk load(Map<Chunk,BaseFullChunk> chunks,Point p)throws IOException{
        Chunk k=chunk(p);BaseFullChunk c=chunks.get(k);
        if(c==null){
            if(!hub.loadChunk(k.x,k.z,false))throw new IOException("Отсутствует существующий чанк "+k);
            c=hub.getChunkIfLoaded(k.x,k.z);
            if(c==null||!c.isGenerated()||!c.isPopulated())throw new IOException("Незавершённый существующий чанк "+k);
            chunks.put(k,c);
        }
        return c;
    }
    private Material actual(BaseFullChunk c,Point p){return new Material(c.getBlockId(p.x()&15,p.y(),p.z()&15),c.getBlockData(p.x()&15,p.y(),p.z()&15));}
    private Material baseline(Point p){int b=decor.get(p.x(),p.y(),p.z());return new Material(b>>4,b&15);}
    private boolean clearLayer(BaseFullChunk c,Point p){return c.getBlockId(p.x()&15,p.y(),p.z()&15,1)==Block.AIR;}
    private String type(Addition a){
        if(a.point().equals(a.kiosk().sign()))return BlockEntity.SIGN;
        return switch(a.kiosk().chestId()){
            case Block.ENDER_CHEST -> BlockEntity.ENDER_CHEST;
            case Block.CHEST -> BlockEntity.CHEST;
            case Block.BARREL -> BlockEntity.BARREL;
            default -> throw new IllegalStateException("Unknown case tile type");
        };
    }
    private String role(Addition a){return a.point().equals(a.kiosk().sign())?"sign":"case";}
    private boolean tagOwned(Addition a,BlockEntity tile){
        return tile!=null&&!tile.closed&&tile.namedTag!=null&&a.kiosk().id().equals(tile.namedTag.getString(TAG))&&role(a).equals(tile.namedTag.getString(ROLE));
    }
    private boolean correctTile(Addition a,BlockEntity tile){
        if(!tagOwned(a,tile))return false;
        if(role(a).equals("sign")){
            if(!(tile instanceof BlockEntitySign sign))return false;
            return Arrays.equals(sign.getText(),a.kiosk().signText());
        }
        if(a.kiosk().chestId()==Block.ENDER_CHEST)return tile instanceof BlockEntityEnderChest;
        if(a.kiosk().chestId()==Block.CHEST&&(!(tile instanceof BlockEntityChest chest)||chest.isPaired()))return false;
        if(a.kiosk().chestId()==Block.BARREL&&!(tile instanceof BlockEntityBarrel))return false;
        return tile instanceof InventoryHolder holder&&holder.getInventory().isEmpty();
    }
    private boolean liveCase(Kiosk k){
        if(!ready||!validHub())return false;
        // An empty server may unload verified hub chunks between console commands.
        // Never generate missing chunks: only load known completed case coordinates.
        for(int x=k.x()-3;x<=k.x()+1;x++)for(int z=k.z()-1;z<=k.z()+1;z++){
            int cx=x>>4,cz=z>>4;
            if(hub.getChunkIfLoaded(cx,cz)==null&&!hub.loadChunk(cx,cz,false))return false;
            BaseFullChunk c=hub.getChunkIfLoaded(cx,cz);
            if(c==null||!c.isGenerated()||!c.isPopulated())return false;
        }
        for(Point p:List.of(k.chest(),k.sign())){
            Addition a=layout.at(p);Block b=hub.getBlock(p.x(),p.y(),p.z(),0,false);
            if(b.getId()!=a.material().id()||b.getDamage()!=a.material().data()||!correctTile(a,hub.getBlockEntity(vector(p))))return false;
        }
        // Do not open an invisible/removed trigger zone if an external editor changed the carpet.
        for(int x=k.x()-3;x<k.x()-1;x++)for(int z=k.z()-1;z<=k.z()+1;z++){
            Block b=hub.getBlock(x,FLOOR+1,z,0,false);
            if(b.getId()!=Block.CARPET||b.getDamage()!=k.carpetColor())return false;
        }
        return true;
    }
    private static final class Issues {
        int count;final List<String> examples=new ArrayList<>();
        void add(String line){count++;if(examples.size()<12)examples.add(line);}
    }
    private void reserved(Map<Chunk,BaseFullChunk> chunks,Issues issues)throws IOException{
        // Full existing decorated area is an invariant, not a source of replacement blocks.
        for(HubDecoration.Addition a:decor.additions()){
            Point p=a.point();BaseFullChunk c=load(chunks,p);
            if(!actual(c,p).equals(a.material())||!clearLayer(c,p))
                issues.add("Изменён декор 0.6: "+show(p));
        }
        for(int x=-3;x<=3;x++)for(int z=HubLayout.SPAWN_Z-2;z<=HubLayout.SPAWN_Z+2;z++)for(int y=FLOOR;y<=FLOOR+3;y++){
            Point p=new Point(x,y,z);BaseFullChunk c=load(chunks,p);
            if(!actual(c,p).equals(baseline(p)))issues.add("Изменена точка входа "+show(p));
        }
        for(Point p:HubDecoration.protectedNpcFeet())for(int y=FLOOR;y<=FLOOR+2;y++){
            Point q=new Point(p.x(),y,p.z());BaseFullChunk c=load(chunks,q);
            if(!actual(c,q).equals(baseline(q)))issues.add("Изменено место NPC "+show(q));
        }
        for(HubLayout.Sign s:original.signs()){
            Point p=new Point(s.x(),s.y(),s.z());BaseFullChunk c=load(chunks,p);
            if(actual(c,p).id()!=Block.SIGN_POST||!(hub.getBlockEntity(vector(p)) instanceof BlockEntitySign))
                issues.add("Нарушена существующая вывеска "+show(p));
        }
        SpawnData configured=storage.load().orElse(null);
        if(configured!=null&&configured.world().equals(SpawnPlugin.WORLD)){
            for(Addition a:layout.additions()){
                Point p=a.point();
                if(Math.abs(p.x()+.5-configured.x())<=3.5&&Math.abs(p.z()+.5-configured.z())<=3.5&&p.y()>=Math.floor(configured.y())-1&&p.y()<=Math.floor(configured.y())+4)
                    issues.add("Зона фактического /spawn "+show(p));
            }
        }
        for(Entity e:hub.getEntities())if(!(e instanceof Player)&&!e.isClosed()&&e.isAlive())
            for(Addition a:layout.additions()){
                Point p=a.point();
                if(Math.abs(p.x()+.5-e.x)<=2.5&&Math.abs(p.z()+.5-e.z)<=2.5&&p.y()>=e.getFloorY()-1&&p.y()<=e.getFloorY()+3)
                    issues.add("Зона существующей сущности "+show(p));
            }
        // Approach is always unobstructed above its thin carpets; three rows, two columns.
        for(Kiosk k:KIOSKS)for(int x=k.x()-3;x<k.x()-1;x++)for(int z=k.z()-1;z<=k.z()+1;z++)for(int y=FLOOR+2;y<=FLOOR+4;y++){
            Point p=new Point(x,y,z);BaseFullChunk c=load(chunks,p);
            if(actual(c,p).id()!=Block.AIR||!clearLayer(c,p)||hub.getBlockEntity(vector(p))!=null)
                issues.add("Закрыт подход к кейсу "+show(p));
        }
    }
    private Scan scan()throws IOException{
        if(!validHub())throw new IOException("Требуется готовая отдельная цитадель с декором 0.6");
        if(!(hub.getProvider() instanceof LevelDBProvider))throw new IOException("Неподдерживаемый тип мира");
        Map<Chunk,BaseFullChunk> chunks=new HashMap<>();
        Issues issues=new Issues();reserved(chunks,issues);
        Set<Material> checked=new HashSet<>();
        for(Addition a:layout.additions())if(checked.add(a.material())){
            Material m=a.material();
            var state=BlockStateMapping.get().getBlockStateFromFullId((m.id()<<Block.DATA_BITS)|m.data());
            if(state.getLegacyId()!=m.id()||state.getLegacyData()!=m.data())
                issues.add("Неподдерживаемое состояние "+m+" -> "+state.getLegacyId()+":"+state.getLegacyData());
        }
        for(var e:layout.anchors().entrySet()){
            Point p=e.getKey();BaseFullChunk c=load(chunks,p);
            if(!actual(c,p).equals(e.getValue()))issues.add("Изменена опора кейса "+show(p));
        }
        int present=0,missing=0,tiles=0;
        for(Addition a:layout.additions()){
            Point p=a.point();BaseFullChunk c=load(chunks,p);Material m=actual(c,p);
            BlockEntity tile=hub.getBlockEntity(vector(p));
            if(!clearLayer(c,p)){issues.add("Занят скрытый слой "+show(p));continue;}
            if(m.id()==Block.AIR&&tile==null){missing++;continue;}
            if(m.equals(a.material())){
                if(a.tile()&&correctTile(a,tile)){present++;tiles++;continue;}
                if(!a.tile()&&tile==null){present++;continue;}
            }
            issues.add("Чужой блок / сущность "+show(p)+" "+m);
        }
        return new Scan(present,missing,tiles,issues.count,List.copyOf(issues.examples));
    }
    private void summary(CommandSender sender,Scan s){
        sender.sendMessage(PREFIX+"План кейсов 0.7: "+layout.count()+" блоков, 3 кейса. Уже на месте: "+s.present+", свободно: "+s.missing+", конфликтов: "+s.conflict+", сущности: "+s.tiles+"/6.");
        sender.sendMessage(PREFIX+"§7Привилегии 60/20, монеты 60/26, NXCoins 60/32; ковровые зоны перед кейсами. Декор, 17 NPC, 10 вывесок и /spawn проверены.");
        for(String line:s.details)sender.sendMessage(PREFIX+"§c"+line);
    }
    void preview(CommandSender sender){
        if(applying){sender.sendMessage(PREFIX+"§eКейсы сейчас устанавливаются.");return;}
        try{summary(sender,scan());}
        catch(IOException|RuntimeException e){plugin.getLogger().error("Case preview refused",e);sender.sendMessage(PREFIX+"§cПроверка не выполнена: "+e.getMessage());}
    }
    void apply(CommandSender sender){
        if(applying){sender.sendMessage(PREFIX+"§eУстановка уже идёт.");return;}
        if(!plugin.getServer().getOnlinePlayers().isEmpty()){sender.sendMessage(PREFIX+"§cУстановка только на пустом сервере.");return;}
        changed=0;
        try{
            Scan s=scan();summary(sender,s);
            if(s.conflict>0){sender.sendMessage(PREFIX+"§cКонфликт: ни один блок не записан.");return;}
            if(s.missing==0&&s.tiles==6){
                completeMarker();ready=true;sender.sendMessage(PREFIX+"§aКейсы уже установлены. Блоки не изменены.");return;
            }
            applying=true;ready=false;
            Map<Chunk,BaseFullChunk> chunks=new HashMap<>();
            Map<Chunk,BaseFullChunk> dirty=new LinkedHashMap<>();
            for(Addition a:layout.additions()){
                Point p=a.point();BaseFullChunk c=load(chunks,p);Material before=actual(c,p);
                BlockEntity tile=hub.getBlockEntity(vector(p));
                if(before.equals(a.material())&&(!a.tile()&&tile==null||a.tile()&&correctTile(a,tile)))continue;
                if(before.id()!=Block.AIR||tile!=null||!clearLayer(c,p))throw new IOException("Новый конфликт "+show(p));
                Material m=a.material();
                c.setBlock(p.x()&15,p.y(),p.z()&15,m.id(),m.data());dirty.put(chunk(p),c);
                if(!actual(c,p).equals(m))throw new IOException("Не удалось поставить блок "+show(p));
                if(a.tile()){
                    try{createTile(a,c);}
                    catch(RuntimeException|IOException e){
                        // Rollback only this just-added, previously AIR cell; never remove a foreign tile.
                        BlockEntity made=hub.getBlockEntity(vector(p));
                        if(tagOwned(a,made))made.close();
                        if(hub.getBlockEntity(vector(p))==null&&actual(c,p).equals(m))
                            c.setBlock(p.x()&15,p.y(),p.z()&15,Block.AIR,0);
                        throw e;
                    }
                }
                changed++;
            }
            List<CompletableFuture<Void>> writes=new ArrayList<>();
            for(var e:dirty.entrySet()){
                BaseFullChunk c=e.getValue();Chunk k=e.getKey();
                c.recalculateHeightMap();c.populateSkyLight();c.populateBlockLight();c.setLightPopulated();c.setChanged();
                if(!(hub.getProvider() instanceof LevelDBProvider provider))throw new IOException("Неожиданный тип мира");
                writes.add(provider.saveChunkFuture(k.x,k.z,c));
            }
            finish(sender,CompletableFuture.allOf(writes.toArray(new CompletableFuture<?>[0])));
        }catch(IOException|RuntimeException e){fail(sender,e);}
    }
    private void createTile(Addition a,BaseFullChunk chunk)throws IOException{
        Point p=a.point();
        var tag=BlockEntity.getDefaultCompound(vector(p),type(a)).putString(TAG,a.kiosk().id()).putString(ROLE,role(a));
        BlockEntity tile=BlockEntity.createBlockEntity(type(a),chunk,tag);
        if(tile instanceof BlockEntitySign sign){
            sign.setText(a.kiosk().signText());sign.setColor(true,DyeColor.WHITE.getSignColor());sign.setGlowing(true,true);
        }
        if(!correctTile(a,tile))throw new IOException("Не удалось создать защищённую сущность "+show(p));
        tile.setDirty();
    }
    private void completeMarker()throws IOException{
        if(!Files.exists(worldPath.resolve(MARKER)))Files.writeString(worldPath.resolve(MARKER),"NEXORA physical case kiosks v1\n",StandardOpenOption.CREATE_NEW);
    }
    private void finish(CommandSender sender,CompletableFuture<Void> commits){
        if(!commits.isDone()){plugin.getServer().getScheduler().scheduleDelayedTask(plugin,()->finish(sender,commits),5);return;}
        try{
            commits.join();Scan s=scan();
            if(s.conflict!=0||s.missing!=0||s.tiles!=6)throw new IOException("Проверка сохранённых кейсов не прошла");
            completeMarker();ready=true;applying=false;
            sender.sendMessage(PREFIX+"§a3 физических кейса готовы: добавлено "+changed+", проверено "+s.present+" блоков и 6 сущностей. Подойдите к ковру или нажмите кейс.");
        }catch(IOException|RuntimeException e){fail(sender,e);}
    }
    private void fail(CommandSender sender,Exception e){
        ready=false;applying=false;
        plugin.getLogger().error("Physical case installation stopped safely",e);
        sender.sendMessage(PREFIX+"§cУстановка остановлена: "+e.getMessage()+". Добавлено до "+changed+" новых блоков; чужие блоки не перезаписывались.");
    }

    private boolean inventoryBusy(Player p){
        if(p.formOpen||personalInventory.contains(p.getUniqueId()))return true;
        if(p.getTopWindow().filter(inv->inv!=p.getCraftingGrid()).isPresent())return true;
        Plugin uiPlugin=plugin.getServer().getPluginManager().getPlugin("NEXORA_UI");
        if(uiPlugin==null||!uiPlugin.isEnabled())return true;
        try{return !(uiPlugin instanceof ChestUI ui)||ui.hasOpenOrPending(p);}
        catch(LinkageError e){return true;} // older/incompatible UI: fail closed; no automatic opening
    }
    private boolean eligible(Player p,Kiosk k){
        return ready&&p.isOnline()&&p.isAlive()&&p.spawned&&!p.isSpectator()&&managed(p)&&!pvp.inCombat(p)&&
                (k.zone(p.x,p.y,p.z)||p.distanceSquared(vector(k.chest()))<=25||p.distanceSquared(vector(k.sign()))<=25)&&
                !inventoryBusy(p)&&liveCase(k);
    }
    private void open(Player p,Kiosk k){
        if(!eligible(p,k))return;
        // Exact same authorization event as a chat command. Rewrites/cancellation are respected;
        // never dispatch an unrelated rewritten command, and never invoke as console.
        String action="/"+k.action();
        PlayerCommandPreprocessEvent event=new PlayerCommandPreprocessEvent(p,action);
        plugin.getServer().getPluginManager().callEvent(event);
        if(event.isCancelled()||!action.equals(event.getMessage())||!eligible(p,k))return;
        if(plugin.getServer().getCommandMap().getCommand("cases")==null){p.sendMessage(PREFIX+"§eМеню кейсов пока недоступно.");return;}
        plugin.getServer().dispatchCommand(p,k.action());
    }
    void tick(){
        if(!ready||!validHub()){gate.clear();return;}
        Set<UUID> members=new HashSet<>();
        for(Player p:hub.getPlayers().values()){
            UUID id=p.getUniqueId();members.add(id);
            Kiosk k=zoneAt(p.x,p.y,p.z);
            CaseGate.Decision decision=gate.observe(id,k==null?null:k.id(),k!=null&&eligible(p,k),now());
            if(decision==CaseGate.Decision.OPEN)open(p,k);
            else if(decision==CaseGate.Decision.BLOCKED&&p.isOnline())
                p.sendActionBar("§dNEXORA §7» §f"+k.title()+" §7• нажмите кейс для меню");
        }
        gate.retain(members);
    }
    private boolean ownsTouch(Point p,Kiosk k){
        Addition a=layout.at(p);return a!=null&&a.tile()&&tagOwned(a,hub.getBlockEntity(vector(p)));
    }
    boolean tap(Player p,Block block){
        if(!managed(p)||!managed(block))return false;
        Point q=point(block);Kiosk k=touchAt(q);
        if(k==null||!ownsTouch(q,k))return false;
        // Always suppress native chest/ender chest/barrel/sign interaction for our displays.
        if(!ready){p.sendMessage(PREFIX+"§eЭтот кейс пока недоступен.");return true;}
        if(p.distanceSquared(block)>25)return true;
        plugin.getServer().getScheduler().scheduleTask(plugin,()->{
            if(!p.isOnline()||!managed(p)||p.distanceSquared(vector(q))>25||!ownsTouch(q,k))return;
            if(gate.tap(p.getUniqueId(),k.id(),eligible(p,k),now()))open(p,k);
        });
        return true;
    }
    boolean protectedBlock(Position block){
        if(!managed(block))return false;
        Point p=point(block);
        if(!layout.protectedPoint(p))return false;
        Kiosk k=touchAt(p);
        return applying||ready||Files.isRegularFile(worldPath.resolve(MARKER))||k!=null&&ownsTouch(p,k);
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void noPhysicalInventory(InventoryOpenEvent e){
        if(!(e.getInventory().getHolder() instanceof BlockEntity tile)||!managed(tile))return;
        Addition a=layout.at(point(tile));
        if(a!=null&&a.tile()&&tagOwned(a,tile))e.setCancelled(true);
    }
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true)
    public void personalOpen(InventoryOpenEvent e){
        Player p=e.getPlayer();
        if(p.spawned&&e.getInventory()==p.getInventory())personalInventory.add(p.getUniqueId());
    }
    @EventHandler public void personalClose(InventoryCloseEvent e){
        if(e.getInventory()==e.getPlayer().getInventory())personalInventory.remove(e.getPlayer().getUniqueId());
    }
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true)
    public void closePacket(DataPacketReceiveEvent e){
        if(e.getPacket() instanceof ContainerClosePacket packet){
            Player p=e.getPlayer();
            if(packet.windowId==-1||packet.windowId==p.getWindowId(p.getInventory()))personalInventory.remove(p.getUniqueId());
        }
    }
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true)
    public void teleport(PlayerTeleportEvent e){
        personalInventory.remove(e.getPlayer().getUniqueId());
        if(!managed(e.getTo())||!managed(e.getFrom()))gate.clear(e.getPlayer().getUniqueId());
    }
    @EventHandler public void quit(PlayerQuitEvent e){UUID id=e.getPlayer().getUniqueId();personalInventory.remove(id);gate.clear(id);}
    @EventHandler public void join(PlayerJoinEvent e){UUID id=e.getPlayer().getUniqueId();personalInventory.remove(id);gate.clear(id);}
}
