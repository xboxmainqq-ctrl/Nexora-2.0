package ru.nexora.gameplay.ui;

import cn.nukkit.Player;
import cn.nukkit.block.BlockID;
import cn.nukkit.blockentity.BlockEntity;
import cn.nukkit.blockentity.BlockEntitySpawnable;
import cn.nukkit.command.*;
import cn.nukkit.event.*;
import cn.nukkit.event.inventory.*;
import cn.nukkit.event.player.*;
import cn.nukkit.event.server.DataPacketReceiveEvent;
import cn.nukkit.inventory.*;
import cn.nukkit.form.window.FormWindowSimple;
import cn.nukkit.form.element.ElementButton;
import cn.nukkit.form.response.FormResponseSimple;
import java.nio.file.*;
import java.io.*;
import cn.nukkit.inventory.transaction.action.*;
import cn.nukkit.item.Item;
import cn.nukkit.level.Level;
import cn.nukkit.level.GlobalBlockPalette;
import cn.nukkit.math.Vector3;
import cn.nukkit.nbt.NBTIO;
import cn.nukkit.nbt.tag.CompoundTag;
import cn.nukkit.network.protocol.*;
import cn.nukkit.network.protocol.types.NetworkInventoryAction;
import cn.nukkit.network.protocol.types.inventory.ContainerType;
import cn.nukkit.network.protocol.types.AuthInputAction;
import cn.nukkit.network.protocol.types.inventory.itemstack.request.ItemStackRequest;
import cn.nukkit.network.protocol.types.inventory.itemstack.response.*;
import cn.nukkit.network.protocol.types.inventory.itemstack.request.action.*;
import cn.nukkit.plugin.PluginBase;
import ru.nexora.nukkit.NexoraPlugin;
import ru.nexora.nukkit.VisualTheme;
import java.nio.ByteOrder;
import java.util.*;
import java.util.function.Consumer;

/** Read-only 54-slot fake chest. Every mutation path is rejected; buttons dispatch on the main thread. */
public final class ChestUI extends PluginBase implements Listener {
    public record Button(int slot,int icon,String name,List<String> lore,Consumer<Player> action,Item preview) {
        public Button {
            lore=List.copyOf(lore);
            preview=preview==null?null:preview.clone();
        }
        // Keep the 0.6 canonical and varargs signatures for existing modules.
        public Button(int slot,int icon,String name,List<String> lore,Consumer<Player> action){this(slot,icon,name,lore,action,null);}
        public Button(int slot,int icon,String name,Consumer<Player> action,String... lore){this(slot,icon,name,List.of(lore),action,null);}
        public Button(int slot,Item preview,String name,Consumer<Player> action,String... lore){this(slot,339,name,List.of(lore),action,Objects.requireNonNull(preview));}
        @Override public Item preview(){return preview==null?null:preview.clone();}
    }
    private record Pos(Level level,int x,int y,int z,int dx,int dz){
        int meta(){return dx==1?2:4;}
        Vector3 first(){return new Vector3(x,y,z);}
        Vector3 second(){return new Vector3(x+dx,y,z+dz);}
    }
    private static final String MARK="nexora_ui_button";
    private final Map<UUID,Session> sessions=new HashMap<>();
    private long openedCount,clickCount,requestCount,ackCount,failedOpenCount,pageCount,formCount,formClicks,ambiguousCloseCount;
    private final Map<UUID,Long> settleUntil=new HashMap<>();
    private final Properties viewModes=new Properties();
    private Path modeFile;
    private final Deque<String> trace=new ArrayDeque<>();
    private final Map<UUID,FormSession> forms=new HashMap<>();
    private static final class FormSession {
        final FormWindowSimple window;final List<Button> actions;int id=-1;
        FormSession(FormWindowSimple window,List<Button> actions){this.window=window;this.actions=List.copyOf(actions);}
    }
    private void note(String message){trace.addLast(message);if(trace.size()>30)trace.removeFirst();}
    private int settleDelay(Player p){return (int)Math.max(0,settleUntil.getOrDefault(p.getUniqueId(),0L)-getServer().getTick());}
    private static final class ClosedWindow {
        final int id; final long expires, deadlineTick; boolean awaiting;
        ClosedWindow(int id,long expires,long deadlineTick,boolean awaiting){this.id=id;this.expires=expires;this.deadlineTick=deadlineTick;this.awaiting=awaiting;}
    }
    private final Map<UUID,Deque<ClosedWindow>> recentClosed=new HashMap<>();
    private static final class Session {
        final Pos pos; final Menu window;final Set<Integer> requests=new LinkedHashSet<>();
        boolean closed,clicked,restored,silentClose,staged;long openedAt;int generation;
        Session(Pos p,Menu m){pos=p;window=m;}
    }
    private Map<Integer,Button> normalize(String title,List<Button> list){
        Map<Integer,Button> entries=new TreeMap<>();
        list.forEach(b->{if(b.slot>=0&&b.slot<54)entries.put(b.slot,b);});
        entries.putIfAbsent(53,new Button(53,166,"§c§lЗакрыть",this::close,"§7Вернуться в игру"));
        if(!title.contains("ГЛАВНОЕ МЕНЮ"))entries.putIfAbsent(49,new Button(49,399,"§6§lГлавное меню",command("menu"),"§7Все разделы NEXORA"));
        entries.putIfAbsent(4,new Button(4,339,"§6§l"+VisualTheme.clean(title),null,"§7Текущий раздел"));
        return entries;
    }
    private final class Menu extends ContainerInventory {
        private String label;private final Map<Integer,Button> buttons=new HashMap<>();
        Menu(String title,List<Button> list){
            super(null,InventoryType.DOUBLE_CHEST);replace(title,list);
        }
        void replace(String title,List<Button> list){
            label=title;buttons.clear();buttons.putAll(normalize(title,list));
            for(int i=0;i<54;i++){
                Button b=buttons.get(i);
                if(b==null){
                    if(i<9||i>=45||i%9==0||i%9==8)setItem(i,icon(160,i==0||i==8||i==45||i==53||i==4||i==49?4:i%3==0?15:10,"§r ",List.of()),false);
                    else clear(i,false);
                }else setItem(i,b.preview()==null?icon(b.icon(),0,b.name(),b.lore()):previewIcon(b),false);
            }
        }
        @Override public String getTitle(){return label;}
        @Override public void onOpen(Player p){
            Session s=sessions.get(p.getUniqueId());if(s==null||s.window!=this)return;
            s.openedAt=System.currentTimeMillis();openedCount++;viewers.add(p);
            // Nukkit's native double chest uses the higher-coordinate half as the holder.
            Vector3 holder=s.pos.second();ContainerOpenPacket pk=new ContainerOpenPacket();pk.windowId=p.getWindowId(this);pk.type=getType().getNetworkType();
            pk.x=holder.getFloorX();pk.y=holder.getFloorY();pk.z=holder.getFloorZ();p.dataPacket(pk);sendContents(p);
            lid(p,s,true);note("open #"+pk.windowId+" "+VisualTheme.clean(label));
        }
        @Override public void onClose(Player p){
            Session s=sessions.get(p.getUniqueId());
            int id=p.getWindowId(this);boolean matching=s!=null&&s.window==this;
            boolean response=p.getClosingWindowId()==id;
            if(id>=0){
                boolean silent=p.getClosingWindowId()==Integer.MAX_VALUE||(matching&&s.silentClose);
                rememberClose(p,id,!response&&!silent);
                note("close #"+id+" response="+response+" silent="+silent);
                if(!silent)sendClose(p,id,!response);
            }
            viewers.remove(p);
            if(matching){
                s.closed=true;lid(p,s,false);restoreLater(p,s);cleanup(p);
                if(!s.clicked)sessions.remove(p.getUniqueId(),s);
            }
        }
    }
    @Override public void onEnable(){
        try{
            Files.createDirectories(getDataFolder().toPath());modeFile=getDataFolder().toPath().resolve("menu-mode.properties");
            if(Files.exists(modeFile))try(Reader r=Files.newBufferedReader(modeFile)){viewModes.load(r);}
        }catch(IOException e){getLogger().warning("Menu preferences could not be loaded: "+e.getMessage());}
        getServer().getPluginManager().registerEvents(this,this);
        getServer().getLogger().info("NEXORA UI 0.8.2: acknowledged close handshake, deferred chest opens, mobile fallback");
    }
    private boolean formMode(Player p){return "form".equals(viewModes.getProperty(p.getUniqueId().toString()));}
    private void setMode(Player p,String mode)throws IOException{
        if(modeFile==null)throw new IOException("Menu preference file unavailable");
        String key=p.getUniqueId().toString(),previous=viewModes.getProperty(key);
        if(mode.equals("form"))viewModes.setProperty(key,mode);else viewModes.remove(key);
        Path temp=modeFile.resolveSibling(modeFile.getFileName()+".tmp");
        try{
            try(Writer w=Files.newBufferedWriter(temp)){viewModes.store(w,"NEXORA menu mode");}
            try{Files.move(temp,modeFile,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
            catch(AtomicMoveNotSupportedException e){Files.move(temp,modeFile,StandardCopyOption.REPLACE_EXISTING);}
        }catch(IOException e){if(previous==null)viewModes.remove(key);else viewModes.setProperty(key,previous);throw e;}
    }
    private void showForm(Player p,String title,List<Button> buttons){
        close(p);Map<Integer,Button> entries=normalize(title,buttons);
        List<Button> actions=entries.values().stream().filter(b->b.action()!=null).toList();
        StringBuilder information=new StringBuilder("§7Резервное мобильное меню. /uimode chest — двойной сундук.\n");
        for(Button b:entries.values())if(b.action()==null){
            information.append("§6").append(VisualTheme.clean(b.name())).append("§r\n");
            for(String l:b.lore())information.append("§7").append(VisualTheme.clean(l)).append("§r\n");
            if(information.length()>8500){information.append("…");break;}
        }
        FormWindowSimple form=new FormWindowSimple("NEXORA §6» §r"+VisualTheme.clean(title),information.toString());
        for(Button b:actions){
            StringBuilder text=new StringBuilder(VisualTheme.clean(b.name()));
            for(String lore:b.lore())if(text.length()<260)text.append("\n§7").append(VisualTheme.clean(lore)).append("§r");
            form.addButton(new ElementButton(text.toString()));
        }
        FormSession pending=new FormSession(form,actions);forms.put(p.getUniqueId(),pending);
        getServer().getScheduler().scheduleDelayedTask(this,()->{
            if(forms.get(p.getUniqueId())!=pending||!p.isOnline()||!p.isAlive())return;
            if(foreignWindow(p)){forms.remove(p.getUniqueId(),pending);failedOpenCount++;p.sendMessage("§eЗакройте другой интерфейс и повторите команду.");return;}
            pending.id=p.showFormWindow(form);
            if(pending.id<0){forms.remove(p.getUniqueId(),pending);failedOpenCount++;p.sendMessage("§cНе удалось открыть форму. Повторите команду.");}
            else {formCount++;note("form #"+pending.id+" "+VisualTheme.clean(title));}
        },Math.max(3,settleDelay(p)));
    }
    @EventHandler public void formResponse(PlayerFormRespondedEvent e){
        Player p=e.getPlayer();FormSession form=forms.get(p.getUniqueId());
        if(form==null||form.id!=e.getFormID()||form.window!=e.getWindow())return;
        forms.remove(p.getUniqueId(),form);
        if(e.wasClosed()||!(e.getResponse() instanceof FormResponseSimple result))return;
        int choice=result.getClickedButtonId();if(choice<0||choice>=form.actions.size())return;
        Button button=form.actions.get(choice);formClicks++;note("form select slot "+button.slot());
        getServer().getScheduler().scheduleDelayedTask(this,()->{
            if(!p.isOnline()||!p.isAlive()||foreignWindow(p)||hasOpenOrPending(p))return;
            try{button.action().accept(p);}catch(RuntimeException ex){getLogger().error("Form action failed",ex);p.sendMessage("§cОшибка меню.");}
        },1);
    }
    private void sendClose(Player p,int id,boolean initiated){
        ContainerClosePacket response=new ContainerClosePacket();response.windowId=id;
        response.type=ContainerType.CONTAINER;response.wasServerInitiated=initiated;p.dataPacket(response);
        note("tx close #"+id+" flag="+initiated);
    }
    private void rememberClose(Player p,int id,boolean awaiting){
        long now=System.currentTimeMillis();Deque<ClosedWindow> windows=recentClosed.computeIfAbsent(p.getUniqueId(),ignored->new ArrayDeque<>());
        windows.removeIf(w->w.id==id||w.expires<now);
        windows.addLast(new ClosedWindow(id,now+10000,(long)getServer().getTick()+36,awaiting));
        settleUntil.put(p.getUniqueId(),(long)getServer().getTick()+8);
        while(windows.size()>12)windows.removeFirst();
    }
    private ClosedWindow pendingClose(Player p){
        Deque<ClosedWindow> windows=recentClosed.get(p.getUniqueId());
        if(windows==null)return null;
        for(var iter=windows.descendingIterator();iter.hasNext();){ClosedWindow w=iter.next();if(w.awaiting)return w;}
        return null;
    }
    private void acknowledge(Player p,ClosedWindow w){
        if(!w.awaiting)return;
        w.awaiting=false;ackCount++;
        sendClose(p,w.id,false); // Bedrock expects response even to a server-requested close.
        settleUntil.put(p.getUniqueId(),(long)getServer().getTick()+4);
    }
    private Item icon(int id,int meta,String label,List<String> lore){return decorateItem(Item.get(id,meta,1),label,lore);}
    private Item previewIcon(Button button){
        Item original=button.preview();
        // Keep the actual model, metadata and enchant glint, not IDs, signed gear tokens, or arbitrary item NBT.
        var ench=original.getEnchantments();
        original.clearNamedTag();original.setStackNetId(0);
        if(ench.length>0)original.addEnchantment(ench);
        return decorateItem(original,button.name(),button.lore());
    }
    private Item decorateItem(Item item,String label,List<String> lore){
        Item i=item.isNull()?Item.get(339):item;
        i.setStackNetId(0);i.setCount(1);i.setCustomName("§r"+label);
        if(!lore.isEmpty())i.setLore(lore.toArray(String[]::new));
        CompoundTag t=i.hasCompoundTag()?i.getNamedTag():new CompoundTag();t.putByte(MARK,1);i.setNamedTag(t);
        return i;
    }
    private boolean marked(Item i){return i!=null&&i.hasCompoundTag()&&i.getNamedTag().contains(MARK);}
    private void cleanup(Player p){
        if(!p.isOnline())return;
        for(var e:p.getInventory().getContents().entrySet())if(marked(e.getValue()))p.getInventory().clear(e.getKey());
        if(marked(p.getCursorInventory().getItem(0)))p.getCursorInventory().clear(0);
    }
    public boolean hasOpenOrPending(Player p){
        Session s=sessions.get(p.getUniqueId());return forms.containsKey(p.getUniqueId())||s!=null&&(!s.closed||s.clicked);
    }
    private boolean foreignWindow(Player p){
        return p.formOpen||p.getTopWindow().filter(inv->inv!=p.getCraftingGrid()&&!(inv instanceof Menu)).isPresent();
    }
    private boolean air(Level level,int x,int y,int z){
        return level.isChunkLoaded(x>>4,z>>4)&&level.getBlock(new Vector3(x,y,z)).isAir();
    }
    private Pos findPosition(Player p){
        Level level=p.getLevel();int x=p.getFloorX(),z=p.getFloorZ(),y=p.getFloorY();
        int min=level.getDimensionData().getMinHeight(),max=level.getDimensionData().getMaxHeight();
        for(int dy:new int[]{2,3,4,5,1,0,-1}){
            int yy=y+dy;if(yy<min||yy>=max)continue;
            for(int radius=0;radius<=3;radius++)for(int ox=-radius;ox<=radius;ox++)for(int oz=-radius;oz<=radius;oz++){
                if(Math.max(Math.abs(ox),Math.abs(oz))!=radius)continue;
                for(int[] d:new int[][]{{1,0},{0,1}}){
                    int ax=x+ox,az=z+oz,bx=ax+d[0],bz=az+d[1];
                    if(dy<=1&&(Math.max(Math.abs(ox),Math.abs(oz))<2||Math.max(Math.abs(ox+d[0]),Math.abs(oz+d[1]))<2))continue;
                    if(air(level,ax,yy,az)&&air(level,bx,yy,bz))return new Pos(level,ax,yy,az,d[0],d[1]);
                }
            }
        }
        return null;
    }
    public void open(Player p,String title,List<Button> buttons){
        if(!p.isOnline()||!p.isAlive())return;
        if(formMode(p)){showForm(p,title,buttons);return;}
        Session current=sessions.get(p.getUniqueId());
        // Navigation does not close/reopen a chest. Refresh all 54 slots in the same window,
        // new stack IDs, same window ID, no old close acknowledgement to race the next page.
        if(current!=null&&current.clicked&&!current.closed&&p.getLevel()==current.pos.level&&!foreignWindow(p)
                &&p.distanceSquared(current.pos.first())<=64){
            current.generation++;current.clicked=false;current.openedAt=System.currentTimeMillis();
            current.window.replace(themed(p,title),buttons);
            if(active(p)==current){current.window.sendContents(p);pageCount++;note("page #"+p.getWindowId(current.window)+" "+VisualTheme.clean(title));}
            return;
        }
        if(current!=null&&!current.closed)note("fresh open replaces #"+p.getWindowId(current.window));
        close(p);
        if(foreignWindow(p)){failedOpenCount++;p.sendMessage("§eЗакройте обычный инвентарь и попробуйте ещё раз. /uimode form — мобильное меню.");return;}
        Pos pos=findPosition(p);
        if(pos==null){failedOpenCount++;p.sendMessage("§cДля сундука нужно свободное место рядом. /uimode form — мобильное меню.");return;}
        Menu m=new Menu(themed(p,title),buttons);Session session=new Session(pos,m);sessions.put(p.getUniqueId(),session);
        getServer().getScheduler().scheduleDelayedTask(this,()->{
            if(!p.isOnline()||sessions.get(p.getUniqueId())!=session||session.closed)return;
            if(p.getLevel()!=pos.level||foreignWindow(p)||p.distanceSquared(pos.first())>64
                ||!air(pos.level,pos.x,pos.y,pos.z)||!air(pos.level,pos.x+pos.dx,pos.y,pos.z+pos.dz)){
                failedOpenCount++;close(p);p.sendMessage("§eНе удалось подготовить сундук. /uimode form — мобильное меню.");return;
            }
            try{
                session.staged=true;
                p.dataPacket(chest(p,pos.first(),pos.meta()));p.dataPacket(chest(p,pos.second(),pos.meta()));
                String chestTitle=themed(p,"МЕНЮ");
                p.dataPacket(chestTag(pos.first(),pos.second(),false,chestTitle));p.dataPacket(chestTag(pos.second(),pos.first(),true,chestTitle));
            }catch(Exception e){sessions.remove(p.getUniqueId(),session);restore(p,session);getLogger().error("Failed to prepare chest",e);return;}
            scheduleOpen(p,session,0,8);
        },Math.max(1,settleDelay(p)));
    }
    private void scheduleOpen(Player p,Session s,int attempt,int delay){
        getServer().getScheduler().scheduleDelayedTask(this,()->{
            if(!p.isOnline()||sessions.get(p.getUniqueId())!=s||s.closed)return;
            Pos pos=s.pos;
            if(p.getLevel()!=pos.level||p.distanceSquared(pos.first())>64||p.distanceSquared(pos.second())>64||foreignWindow(p)
               ||!air(pos.level,pos.x,pos.y,pos.z)||!air(pos.level,pos.x+pos.dx,pos.y,pos.z+pos.dz)){
                failedOpenCount++;close(p);p.sendMessage("§eНе удалось открыть меню: освободите место и повторите команду.");return;
            }
            ClosedWindow pending=pendingClose(p);
            if(pending!=null){
                // Do not race a new ContainerOpen ahead of the client's close response.
                if(getServer().getTick()<pending.deadlineTick){scheduleOpen(p,s,attempt,3);return;}
                pending.awaiting=false;failedOpenCount++;note("close timeout #"+pending.id+"; form fallback");
                showForm(p,s.window.getTitle(),new ArrayList<>(s.window.buttons.values()));return;
            }
            if(settleDelay(p)>0){scheduleOpen(p,s,attempt,settleDelay(p));return;}
            if(p.addWindow(s.window)==-1){
                if(attempt<2){scheduleOpen(p,s,attempt+1,4);return;}
                failedOpenCount++;close(p);p.sendMessage("§cМеню не открылось. /uimode form — мобильное меню.");
            }
        },delay);
    }
    private UpdateBlockPacket chest(Player p,Vector3 pos,int meta){
        UpdateBlockPacket b=new UpdateBlockPacket();b.blockRuntimeId=GlobalBlockPalette.getOrCreateRuntimeId(p.protocol,BlockID.CHEST,meta);
        b.flags=UpdateBlockPacket.FLAG_ALL_PRIORITY;b.x=pos.getFloorX();b.y=pos.getFloorY();b.z=pos.getFloorZ();return b;
    }
    private BlockEntityDataPacket chestTag(Vector3 pos,Vector3 pair,boolean lead,String title)throws Exception{
        BlockEntityDataPacket b=new BlockEntityDataPacket();int x=pos.getFloorX(),y=pos.getFloorY(),z=pos.getFloorZ();
        b.x=x;b.y=y;b.z=z;b.namedTag=NBTIO.write(new CompoundTag().putString("id",BlockEntity.CHEST).putInt("x",x).putInt("y",y).putInt("z",z).putString("CustomName",title).putBoolean("isMovable",true).putBoolean("Findable",false).putInt("pairx",pair.getFloorX()).putInt("pairz",pair.getFloorZ()).putBoolean("pairlead",lead),ByteOrder.LITTLE_ENDIAN,true);return b;
    }
    private void lid(Player p,Session s,boolean opened){
        if(!s.staged||!p.isOnline()||p.getLevel()!=s.pos.level)return;
        for(Vector3 pos:List.of(s.pos.first(),s.pos.second())){
            BlockEventPacket packet=new BlockEventPacket();packet.x=pos.getFloorX();packet.y=pos.getFloorY();packet.z=pos.getFloorZ();
            packet.eventType=1;packet.eventData=opened?1:0;p.dataPacket(packet);
        }
    }
    private void restoreLater(Player p,Session s){
        getServer().getScheduler().scheduleDelayedTask(this,()->restore(p,s),4);
    }
    private void restore(Player p,Session s){
        if(s.restored||!s.staged)return;s.restored=true;
        if(!p.isOnline()||p.getLevel()!=s.pos.level)return;
        // Never restore over a newer fake chest; all normal reopen paths are settled first.
        Session newer=sessions.get(p.getUniqueId());
        for(Vector3 pos:List.of(s.pos.first(),s.pos.second())){
            if(newer!=null&&newer!=s&&newer.staged&&!newer.closed&&(pos.equals(newer.pos.first())||pos.equals(newer.pos.second())))continue;
            UpdateBlockPacket b=new UpdateBlockPacket();b.blockRuntimeId=GlobalBlockPalette.getOrCreateRuntimeId(p.protocol,s.pos.level.getBlock(pos).getFullId());
            b.flags=UpdateBlockPacket.FLAG_ALL_PRIORITY;b.x=pos.getFloorX();b.y=pos.getFloorY();b.z=pos.getFloorZ();p.dataPacket(b);
            if(s.pos.level.getBlockEntityIfLoaded(pos) instanceof BlockEntitySpawnable real)real.spawnTo(p);
        }
    }
    public void close(Player p){
        FormSession form=forms.remove(p.getUniqueId());
        if(form!=null&&form.id>=0&&p.formOpen)p.closeFormWindows();
        Session s=sessions.get(p.getUniqueId());if(s==null)return;
        s.clicked=false;s.closed=true;
        if(p.getWindowId(s.window)>=0)p.removeWindow(s.window);
        else if(s.staged){
            settleUntil.put(p.getUniqueId(),(long)getServer().getTick()+6);restoreLater(p,s);
        }
        sessions.remove(p.getUniqueId(),s);cleanup(p);
    }
    private void click(Player p,Session s,int slot){
        if(s==null||s.closed||s.clicked)return;Button b=s.window.buttons.get(slot);if(b==null||b.action()==null)return;
        s.clicked=true;clickCount++;int generation=s.generation;
        note("select #"+p.getWindowId(s.window)+" slot "+slot+" "+VisualTheme.clean(b.name()));
        getServer().getScheduler().scheduleDelayedTask(this,()->{
            if(!p.isOnline()||!p.isAlive()||sessions.get(p.getUniqueId())!=s||s.generation!=generation)return;
            if(s.closed){sessions.remove(p.getUniqueId(),s);s.clicked=false;}
            try{b.action().accept(p);}catch(RuntimeException e){getLogger().error("Menu action failed",e);p.sendMessage("§cОшибка меню.");}
            // A navigation callback refreshes the same window. Non-navigation actions may
            // explicitly close, teleport or open a genuine inventory; otherwise close after a bounded wait.
            getServer().getScheduler().scheduleDelayedTask(this,()->{
                if(sessions.get(p.getUniqueId())==s&&s.generation==generation&&s.clicked)close(p);
            },24);
        },2);
    }
    private Session active(Player p){
        Session s=sessions.get(p.getUniqueId());
        if(s==null||s.closed||p.formOpen)return null;
        int window=p.getWindowId(s.window);
        if(window<0||p.getWindowById(window)!=s.window)return null;
        Inventory top=p.getTopWindow().orElse(null);
        return top==null||top==s.window||top==p.getCraftingGrid()?s:null;
    }
    @EventHandler(priority=EventPriority.LOWEST,ignoreCancelled=true)
    public void openForeign(InventoryOpenEvent e){
        Player player=e.getPlayer();Inventory inv=e.getInventory();
        if(!(inv instanceof Menu)&&inv!=player.getCraftingGrid()&&(inv instanceof ContainerInventory||inv instanceof PlayerEnderChestInventory))
            if(sessions.containsKey(player.getUniqueId()))close(player);
    }
    private int actionSlot(Player p,Session s,ItemStackRequestAction a){
        boolean allowMissing=p.protocol<ProtocolInfo.v1_26_40||
                s.generation==0&&System.currentTimeMillis()-s.openedAt>=250&&settleDelay(p)==0;
        return MenuInput.select(a,slot->{Item item=s.window.getItem(slot);return marked(item)?item.getStackNetId():-1;},allowMissing,p.getCursorInventory().getItem(0).isNull());
    }
    private void rejectRequests(Player p,Session s,List<ItemStackRequest> requests){
        ItemStackResponsePacket response=new ItemStackResponsePacket();
        for(ItemStackRequest request:requests){
            requestCount++;
            response.entries.add(new ItemStackResponse(ItemStackResponseStatus.ERROR,request.getRequestId(),List.of()));
            if(s.clicked||!s.requests.add(request.getRequestId()))continue;
            if(s.requests.size()>256)s.requests.remove(s.requests.iterator().next());
            for(ItemStackRequestAction action:request.getActions()){
                int slot=actionSlot(p,s,action);if(slot>=0){click(p,s,slot);if(s.clicked)break;}
            }
        }
        // The native handler also resyncs the actor/cursor before ERROR; do likewise
        // without ever applying the client request to an actual inventory.
        if(!response.entries.isEmpty()){
            p.getCursorInventory().sendContents(p);p.getInventory().sendContents(p);
            s.window.sendContents(p);p.dataPacket(response);
        }
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void stack(ItemStackRequestActionEvent e){
        Session s=active(e.getPlayer());if(s==null)return;
        e.setCancelled(true);int slot=actionSlot(e.getPlayer(),s,e.getAction());if(slot>=0)click(e.getPlayer(),s,slot);
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void packet(DataPacketReceiveEvent e){
        Player p=e.getPlayer();
        // A genuine network command is issued from chat/gameplay, not by an in-menu
        // server callback. Tear down a ghost session before dispatching that command.
        // This also handles clients that never deliver a close packet.
        if(e.getPacket() instanceof CommandRequestPacket&&sessions.containsKey(p.getUniqueId())){
            note("network command resets stale chest");close(p);return;
        }
        if(e.getPacket() instanceof InteractPacket interaction&&interaction.action==InteractPacket.ACTION_OPEN_INVENTORY
                &&sessions.containsKey(p.getUniqueId())){
            note("normal inventory resets fake chest");close(p);return;
        }
        if(e.getPacket() instanceof ContainerClosePacket packet){
            Deque<ClosedWindow> closed=recentClosed.get(p.getUniqueId());long now=System.currentTimeMillis();
            if(closed!=null){closed.removeIf(w->w.expires<now);if(closed.isEmpty()){recentClosed.remove(p.getUniqueId(),closed);closed=null;}}
            Session current=active(p);
            note("rx close #"+packet.windowId+" type="+packet.type+" flag="+packet.wasServerInitiated+
                    " active="+(current==null?"none":p.getWindowId(current.window)));
            ClosedWindow pending=pendingClose(p);
            // Once a close has been requested, answer the peer's close against that
            // exact ID before sending another ContainerOpen. Duplicate old IDs are
            // harmless and never close the new inventory.
            if(closed!=null&&p.getWindowById(packet.windowId)==null){
                for(ClosedWindow previous:closed)if(previous.id==packet.windowId){
                    e.setCancelled(true);acknowledge(p,previous);return;
                }
            }
            boolean ambiguous=packet.windowId==-1&&(packet.type==ContainerType.CONTAINER||
                    packet.type==ContainerType.NONE||packet.type==ContainerType.INVENTORY);
            if(ambiguous&&pending!=null&&!foreignWindow(p)){
                e.setCancelled(true);ambiguousCloseCount++;acknowledge(p,pending);return;
            }
            if(current!=null&&(packet.windowId==p.getWindowId(current.window)||ambiguous)){
                int id=p.getWindowId(current.window);
                e.setCancelled(true);current.silentClose=true;
                // Client initiated its own close (observed flag=false/type=NONE).
                // Remove the server window, then send the response, not a second
                // server-initiated close. Use the actual opened container type.
                p.removeWindow(current.window);sendClose(p,id,false);ackCount++;return;
            }
            return;
        }
        Session s=active(p);if(s==null)return;
        if(e.getPacket() instanceof ItemStackRequestPacket packet){
            e.setCancelled(true);rejectRequests(p,s,packet.getRequests());return;
        }
        if(e.getPacket() instanceof PlayerAuthInputPacket auth&&auth.getItemStackRequest()!=null){
            rejectRequests(p,s,List.of(auth.getItemStackRequest()));
            auth.setItemStackRequest(null);auth.getInputData().remove(AuthInputAction.PERFORM_ITEM_STACK_REQUEST);return;
        }
        if(!(e.getPacket() instanceof InventoryTransactionPacket packet))return;
        if(packet.transactionType!=InventoryTransactionPacket.TYPE_NORMAL&&packet.transactionType!=InventoryTransactionPacket.TYPE_MISMATCH)return;
        e.setCancelled(true);int wid=p.getWindowId(s.window);
        for(NetworkInventoryAction a:packet.actions)if(a!=null&&a.sourceType==NetworkInventoryAction.SOURCE_CONTAINER&&a.windowId==wid&&a.inventorySlot>=0&&a.inventorySlot<54){
            Item expected=s.window.getItem(a.inventorySlot);
            if(marked(expected)&&a.oldItem!=null&&!a.oldItem.isNull()&&(marked(a.oldItem)||expected.equals(a.oldItem,true,false))){click(p,s,a.inventorySlot);break;}
        }
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void transaction(InventoryTransactionEvent e){
        for(InventoryAction a:e.getTransaction().getActionList())if(a instanceof SlotChangeAction change&&change.getInventory() instanceof Menu m){
            e.setCancelled(true);Player p=e.getTransaction().getSource();Session s=active(p);if(s!=null&&s.window==m&&marked(change.getSourceItem()))click(p,s,change.getSlot());return;
        }
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void inventoryClick(InventoryClickEvent e){if(e.getInventory() instanceof Menu m){e.setCancelled(true);Session s=active(e.getPlayer());if(s!=null&&s.window==m)click(e.getPlayer(),s,e.getSlot());}}
    @EventHandler public void drop(PlayerDropItemEvent e){if(marked(e.getItem()))e.setCancelled(true);}
    @EventHandler public void quit(PlayerQuitEvent e){sessions.remove(e.getPlayer().getUniqueId());forms.remove(e.getPlayer().getUniqueId());recentClosed.remove(e.getPlayer().getUniqueId());settleUntil.remove(e.getPlayer().getUniqueId());}
    @EventHandler(ignoreCancelled=true) public void teleport(PlayerTeleportEvent e){close(e.getPlayer());}
    @EventHandler public void death(PlayerDeathEvent e){close(e.getEntity());}
    @Override public void onDisable(){for(Player p:getServer().getOnlinePlayers().values())close(p);sessions.clear();forms.clear();recentClosed.clear();settleUntil.clear();}
    public static String theme(String title){
        String text=VisualTheme.clean(title);
        if(text.startsWith("NEXORA"))text=text.substring(6).replaceFirst("^\\s*[•|»│]\\s*", "").trim();
        return "§5§lNEXORA§r §8» §0"+text;
    }
    private boolean rich(Player p){
        return getServer().getPluginManager().getPlugin("NEXORA") instanceof NexoraPlugin core&&core.uiGlyphs(p);
    }
    private String themed(Player p,String title){return VisualTheme.icon(rich(p),0)+theme(title);}
    private Button link(Player p,int slot,int item,int glyph,String title,String cmd,String... lore){
        return new Button(slot,item,VisualTheme.icon(rich(p),glyph)+title,command(cmd),lore);
    }
    private Button heading(Player p,int item,int glyph,String title,String... lore){
        return new Button(4,item,VisualTheme.icon(rich(p),glyph)+"§6§l"+title,null,lore);
    }
    private Consumer<Player> command(String name){
        return p->{
            // A GUI command must pass the same command restrictions as typed chat.
            PlayerCommandPreprocessEvent event=new PlayerCommandPreprocessEvent(p,"/"+name);
            getServer().getPluginManager().callEvent(event);
            if(!event.isCancelled()&&event.getMessage().startsWith("/")&&event.getMessage().length()>1)
                getServer().dispatchCommand(p,event.getMessage().substring(1));
        };
    }
    private void top(Player p,boolean kills){
        var core=(ru.nexora.nukkit.NexoraPlugin)getServer().getPluginManager().getPlugin("NEXORA");UUID id=p.getUniqueId();
        var metric=kills?ru.nexora.players.storage.PlayerRepository.TopMetric.KILLS:ru.nexora.players.storage.PlayerRepository.TopMetric.BALANCE;
        core.gameplayTop(metric,10).whenComplete((rows,error)->{
            if(!isEnabled())return;
            getServer().getScheduler().scheduleTask(this,()->{
                Player q=getServer().getPlayer(id).orElse(null);if(q==null)return;
                if(error!=null){q.sendMessage("§cРейтинг пока недоступен.");return;}
                List<Button> b=new ArrayList<>();
                b.add(new Button(4,399,"§dТоп "+(kills?"убийств":"богатства"),null,"§7Учитываются и игроки офлайн","§7Администрация в рейтинг не входит"));
                b.add(new Button(3,266,"§6Монеты",v->top(v,false)));
                b.add(new Button(5,276,"§cУбийства",v->top(v,true)));
                int[] slots={10,11,12,13,14,19,20,21,22,23};
                for(int n=0;n<rows.size();n++){var row=rows.get(n);String safe=row.name().replace("§","").replaceAll("[\r\n]","");
                    b.add(new Button(slots[n],kills?276:266,(n<3?"§6":"§f")+"#"+(n+1)+" §f"+safe,null,"§7"+row.value()+(kills?" убийств":" монет")));}
                if(rows.isEmpty())b.add(new Button(22,340,"§7Рейтинг пока пуст",null));
                b.add(new Button(45,262,"§7Назад",command("menu")));open(q,"ТОП ИГРОКОВ",b);
            });
        });
    }
    @Override public boolean onCommand(CommandSender sender,Command cmd,String label,String[] args){
        if(cmd.getName().equalsIgnoreCase("uiadmin")){
            if(sender instanceof Player){sender.sendMessage("§cТолько консоль.");return true;}
            sender.sendMessage("NEXORA UI 0.8.2: opens="+openedCount+", selections="+clickCount+", stackRequests="+requestCount+
                ", closeAcks="+ackCount+", failedOpens="+failedOpenCount+", pageReplaces="+pageCount+", forms="+formCount+
                ", formSelections="+formClicks+", lateMinusAck="+ambiguousCloseCount+", sessions="+sessions.size());
            if(args.length>0&&args[0].equalsIgnoreCase("trace"))for(String line:trace)sender.sendMessage(line);
            return true;
        }
        if(!(sender instanceof Player p))return true;
        String name=cmd.getName();
        if(name.equals("uimode")){
            if(args.length==1&&args[0].equalsIgnoreCase("reset")){close(p);p.sendMessage("§aОкно сброшено. Откройте /menu.");return true;}
            if(args.length!=1||!Set.of("chest","form").contains(args[0].toLowerCase(Locale.ROOT))){
                p.sendMessage("§6Меню: §f"+(formMode(p)?"мобильная форма":"двойной сундук")+" §7| /uimode form | /uimode chest | /uimode reset");return true;
            }
            try{close(p);String mode=args[0].toLowerCase(Locale.ROOT);setMode(p,mode);p.sendMessage("§aРежим сохранён: "+(mode.equals("form")?"мобильная форма":"двойной сундук")+". Откройте /menu.");}
            catch(IOException e){p.sendMessage("§cНе удалось сохранить режим.");}return true;
        }
        if(name.equals("top")){top(p,args.length==1&&args[0].equalsIgnoreCase("kills"));return true;}
        if(name.equals("profile")){
            var core=(ru.nexora.nukkit.NexoraPlugin)getServer().getPluginManager().getPlugin("NEXORA");
            UUID id=p.getUniqueId();
            core.gameplayProfile(id).thenCombine(core.gameplay().wallet(id),(profile,wallet)->new AbstractMap.SimpleImmutableEntry<>(profile,wallet)).whenComplete((result,error)->{
                if(!isEnabled())return;
                getServer().getScheduler().scheduleTask(this,()->{
                    Player q=getServer().getPlayer(id).orElse(null);if(q==null)return;
                    if(error!=null||result.getKey().isEmpty()){q.sendMessage("§cПрофиль пока недоступен.");return;}
                    var profile=result.getKey().get();var wallet=result.getValue();var rank=core.gameplayRank(id);
                    open(q,"ПРОФИЛЬ",List.of(
                        new Button(13,339,"§d"+profile.lastKnownName(),null,"§7Привилегия: "+rank.color()+rank.displayName()),
                        new Button(20,266,"§6Монеты: "+profile.balance(),null,"§7Игровой баланс"),
                        new Button(22,264,"§dNXCoins: "+wallet.coins(),command("donate"),"§7Донат-валюта"),
                        new Button(24,130,"§dКлючи: "+wallet.keys(),command("cases"),"§7Открыть кейсы"),
                        new Button(30,276,"§aУбийства: "+profile.kills(),null),
                        new Button(32,352,"§cСмерти: "+profile.deaths(),null),
                        new Button(38,399,"§dРейтинг",command("top"),"§7Богатство и убийства"),
                        new Button(40,347,"§bИгровое время",command("playtime"),"§7Посмотреть наигранное время"),
                        new Button(42,340,"§dПривилегии",command("perks"),"§7Доступные способности")
                    ));
                });
            });return true;
        }
        if(name.equals("settings")){
            open(p,"НАСТРОЙКИ",List.of(
                new Button(20,347,"§dСкорборд",command("hud"),"§7Нажми: скрыть / показать","§7Настройка сохраняется"),
                new Button(22,340,"§bПутеводитель",command("guide"),"§7Подсказки по игре"),
                new Button(31,368,"§bЗапросы телепортации",command("tptoggle"),"§7Нажми: разрешить / запретить TPA"),
                new Button(24,339,"§aПравила",command("rules"),"§7Правила честной игры"),
                new Button(39,399,"§6Иконки ресурс-пака",command("uistyle"),"§7Нажми: включить / выключить","§7Если появляются квадраты"),
                new Button(41,54,"§dРежим меню",command(formMode(p)?"uimode chest":"uimode form"),"§7Сундук / мобильная форма")
            ));return true;
        }
        if(name.equals("guide")){
            open(p,"ПУТЕВОДИТЕЛЬ",List.of(
                new Button(10,54,"§e1. Старт",command("kit"),"§7Получить набор • /kit"),
                new Button(12,368,"§b2. Выход в мир",command("rtp"),"§7Случайная телепортация"),
                new Button(14,340,"§d3. Квесты",command("quests"),"§7Сюжет и ежедневки"),
                new Button(16,354,"§a4. Заработок",command("farmer"),"§7Фермер и скупщик"),
                new Button(28,388,"§6Экономика",command("shop"),"§7Магазин /shop","§7Продажа /sell"),
                new Button(30,345,"§bКланы",command("clan"),"§7Клан • /clan","§7Чат • /cc"),
                new Button(32,276,"§cPvP",command("pvprules"),"§7Не выходи из боя"),
                new Button(34,130,"§dДонат и кейсы",command("donate"),"§7NXCoins и бесплатные ключи"),
                new Button(40,339,"§fПолезные команды",null,"§7/spawn • /home • /sethome","§7/tpa • /back • /warps","§7/pay • /balance • /report")
            ));return true;
        }
        if(args.length==1&&args[0].equalsIgnoreCase("list")){
            p.sendMessage("§6NEXORA §7| /menu economy • adventure • rewards • travel");
            p.sendMessage("§7/shop • /buyer • /donorgear • /cases • /casewarp • /uimode form");
            return true;
        }
        String section=args.length==0?"":args[0].toLowerCase(Locale.ROOT);
        switch(section){
            case "economy" -> open(p,"ЭКОНОМИКА",List.of(
                heading(p,266,1,"КАЗНА NEXORA","§7Торговля и богатство"),
                link(p,20,388,10,"§6§lМагазин","shop","§7Купить ресурсы"),
                link(p,22,266,11,"§e§lСкупщик","sell","§7Продать ресурсы"),
                link(p,24,54,11,"§d§lАукцион","ah","§7Игроки продают и покупают"),
                link(p,30,296,25,"§aФермер","farmer","§7Задания и урожай"),
                link(p,32,399,29,"§6Топ игроков","top","§7Богатство и убийства")));
            case "adventure" -> open(p,"ПРИКЛЮЧЕНИЯ",List.of(
                heading(p,340,12,"ПУТЬ ГЕРОЯ","§7Исследуй, сражайся, развивайся"),
                link(p,10,340,12,"§d§lКвесты","quests","§7Сюжет и ежедневки"),
                link(p,12,276,24,"§cОхота","hunt","§7Контракты и бестиарий"),
                link(p,14,49,16,"§5Данжи","dungeon","§7Волны мобов и босс"),
                link(p,16,130,17,"§dАрена событий","arenaevent","§7Физические ивенты"),
                link(p,28,347,17,"§6Ивенты","event","§7Турниры и награды"),
                link(p,30,276,5,"§cPvP","pvprules","§7Боевой режим"),
                link(p,32,345,13,"§bКланы","clan","§7Объедини союзников"),
                link(p,34,296,25,"§aФермер","farmer","§7Фарм и задания")));
            case "rewards" -> open(p,"НАГРАДЫ И ДОНАТ",List.of(
                heading(p,130,14,"СОКРОВИЩНИЦА","§7Игровые награды и привилегии"),
                link(p,20,130,14,"§d§lКейсы","cases","§7Привилегии, монеты и NXCoins"),
                link(p,22,388,15,"§6Подарок дня","daily","§7Ежедневная награда"),
                link(p,24,264,27,"§dДонат","donate","§7Валюта и предметы"),
                link(p,34,276,6,"§6Донат-экипировка","donorgear","§7Мечи, броня, зелья, талисманы"),
                link(p,40,130,14,"§dАллея кейсов","casewarp","§7Телепорт к физическим кейсам"),
                link(p,30,54,26,"§eКиты","kit","§7Бесплатные наборы"),
                link(p,32,340,4,"§dСпособности","perks","§7Бонусы привилегий")));
            case "travel" -> open(p,"ПУТЕШЕСТВИЯ",List.of(
                heading(p,345,20,"КАРТА МИРА","§7Выбери место назначения"),
                link(p,20,399,0,"§d§lЦитадель","spawn","§7Главный спавн"),
                link(p,22,368,20,"§aRTP","rtp","§7Случайная телепортация"),
                link(p,24,345,20,"§bВарпы","warps","§7Общественные точки"),
                link(p,30,381,9,"§bДома","homes","§7Личные точки"),
                link(p,32,340,12,"§eПутеводитель","guide","§7Как начать игру"),
                link(p,34,130,14,"§dАллея кейсов","casewarp","§7Телепорт к физическим кейсам")));
            default -> open(p,"ГЛАВНОЕ МЕНЮ",List.of(
                heading(p,399,0,"ДОБРО ПОЖАЛОВАТЬ","§7NEXORA • GRIEF","§7Выбери направление"),
                link(p,11,266,1,"§6§lЭКОНОМИКА","menu economy","§7Магазин, аукцион, скупщик"),
                link(p,13,276,5,"§d§lПРИКЛЮЧЕНИЯ","menu adventure","§7Квесты, PvP/PvE, данжи"),
                link(p,15,130,14,"§6§lСОКРОВИЩНИЦА","menu rewards","§7Кейсы, донат и награды"),
                link(p,20,345,20,"§b§lПУТЕШЕСТВИЯ","menu travel","§7Спавн, варпы, дома"),
                link(p,22,339,7,"§f§lПРОФИЛЬ","profile","§7Ранг, баланс, статистика"),
                link(p,24,340,12,"§a§lПУТЕВОДИТЕЛЬ","guide","§7Начни свою историю"),
                link(p,28,388,10,"§6Магазин","shop","§7Быстрый доступ"),
                link(p,30,340,12,"§dКвесты","quests","§7Быстрый доступ"),
                link(p,32,130,14,"§dКейсы","cases","§7Быстрый доступ"),
                link(p,34,388,15,"§6Ежедневный подарок","daily","§7Быстрый доступ"),
                link(p,38,381,9,"§bДома","homes"),
                link(p,40,368,20,"§aRTP","rtp"),
                link(p,42,399,29,"§6Топ игроков","top"),
                link(p,45,347,19,"§7Настройки","settings"),
                link(p,47,130,14,"§dАллея кейсов","casewarp","§7К трём физическим кейсам"),
                link(p,49,399,0,"§dНа спавн","spawn"),
                link(p,50,54,26,"§eКиты","kit")));
        }
        return true;
    }
}
