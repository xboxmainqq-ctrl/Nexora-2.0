package ru.nexora.gameplay.ui;

import cn.nukkit.Player;
import cn.nukkit.block.BlockID;
import cn.nukkit.blockentity.BlockEntity;
import cn.nukkit.command.*;
import cn.nukkit.event.*;
import cn.nukkit.event.inventory.*;
import cn.nukkit.event.player.*;
import cn.nukkit.event.server.DataPacketReceiveEvent;
import cn.nukkit.inventory.*;
import cn.nukkit.inventory.transaction.action.*;
import cn.nukkit.item.Item;
import cn.nukkit.level.Level;
import cn.nukkit.level.GlobalBlockPalette;
import cn.nukkit.math.Vector3;
import cn.nukkit.nbt.NBTIO;
import cn.nukkit.nbt.tag.CompoundTag;
import cn.nukkit.network.protocol.*;
import cn.nukkit.network.protocol.types.NetworkInventoryAction;
import cn.nukkit.network.protocol.types.inventory.ContainerSlotType;
import cn.nukkit.network.protocol.types.inventory.itemstack.request.ItemStackRequestSlotData;
import cn.nukkit.network.protocol.types.inventory.itemstack.request.action.*;
import cn.nukkit.plugin.PluginBase;
import java.nio.ByteOrder;
import java.util.*;
import java.util.function.Consumer;

/** Read-only 54-slot fake chest. Every mutation path is rejected; buttons dispatch on the main thread. */
public final class ChestUI extends PluginBase implements Listener {
    public record Button(int slot,int icon,String name,List<String> lore,Consumer<Player> action) {
        public Button(int slot,int icon,String name,Consumer<Player> action,String... lore){this(slot,icon,name,List.of(lore),action);}
    }
    private record Pos(Level level,int x,int y,int z){}
    private static final String MARK="nexora_ui_button";
    private final Map<UUID,Session> sessions=new HashMap<>();
    private static final class Session {final Pos pos; final Menu window;boolean closed,clicked;Session(Pos p,Menu m){pos=p;window=m;}}
    private final class Menu extends ContainerInventory {
        private final String label;private final Map<Integer,Button> buttons=new HashMap<>();
        Menu(String title,List<Button> list){
            super(null,InventoryType.DOUBLE_CHEST);label=title;
            list.forEach(b->{if(b.slot>=0&&b.slot<54)buttons.put(b.slot,b);});
            buttons.putIfAbsent(53,new Button(53,166,"§cЗакрыть",p->{}));
            for(int i=0;i<54;i++){
                Button b=buttons.get(i);
                if(b==null){if(i<9||i>=45)setItem(i,icon(160,7,"§8 ",List.of()),false);}
                else setItem(i,icon(b.icon(),0,b.name(),b.lore()),false);
            }
        }
        @Override public String getTitle(){return label;}
        @Override public void onOpen(Player p){
            Session s=sessions.get(p.getUniqueId());if(s==null||s.window!=this)return;
            viewers.add(p);ContainerOpenPacket pk=new ContainerOpenPacket();pk.windowId=p.getWindowId(this);pk.type=getType().getNetworkType();pk.x=s.pos.x;pk.y=s.pos.y;pk.z=s.pos.z;p.dataPacket(pk);sendContents(p);
        }
        @Override public void onClose(Player p){super.onClose(p);Session s=sessions.get(p.getUniqueId());if(s!=null&&s.window==this){s.closed=true;restore(p,s);cleanup(p);}}
    }
    @Override public void onEnable(){getServer().getPluginManager().registerEvents(this,this);}
    private Item icon(int id,int meta,String label,List<String> lore){
        Item i=Item.get(id,meta,1);if(i.isNull())i=Item.get(339);i.setCount(1);i.setCustomName("§r"+label);if(!lore.isEmpty())i.setLore(lore.toArray(String[]::new));CompoundTag t=i.hasCompoundTag()?i.getNamedTag():new CompoundTag();t.putByte(MARK,1);i.setNamedTag(t);return i;
    }
    private boolean marked(Item i){return i!=null&&i.hasCompoundTag()&&i.getNamedTag().contains(MARK);}
    private void cleanup(Player p){
        if(!p.isOnline())return;
        for(var e:p.getInventory().getContents().entrySet())if(marked(e.getValue()))p.getInventory().clear(e.getKey());
        if(marked(p.getCursorInventory().getItem(0)))p.getCursorInventory().clear(0);
    }
    public void open(Player p,String title,List<Button> buttons){
        if(!p.isOnline())return;
        close(p);
        Level level=p.getLevel();int x=p.getFloorX(),z=p.getFloorZ(),y=p.getFloorY();Pos pos=null;
        int min=level.getDimensionData().getMinHeight(),max=level.getDimensionData().getMaxHeight();
        for(int dy=2;dy<=5&&pos==null;dy++){int yy=y+dy;if(yy<min||yy>=max)continue;
            for(int dx=-1;dx<=1;dx++)if(level.getBlock(new Vector3(x+dx,yy,z)).isAir()&&level.getBlock(new Vector3(x+dx+1,yy,z)).isAir()){pos=new Pos(level,x+dx,yy,z);break;}
        }
        if(pos==null){p.sendMessage("§cДля меню нужно свободное место рядом. Перейдите на открытое место.");return;}
        Menu m=new Menu(title,buttons);Session s=new Session(pos,m);sessions.put(p.getUniqueId(),s);
        try{
            p.dataPacket(chest(p,pos.x,pos.y,pos.z));p.dataPacket(chest(p,pos.x+1,pos.y,pos.z));
            p.dataPacket(chestTag(pos.x,pos.y,pos.z,pos.x+1,true,title));p.dataPacket(chestTag(pos.x+1,pos.y,pos.z,pos.x,false,title));
        }catch(Exception e){sessions.remove(p.getUniqueId(),s);restore(p,s);getLogger().error("Failed to prepare chest",e);return;}
        getServer().getScheduler().scheduleDelayedTask(this,()->{
            if(!p.isOnline()||sessions.get(p.getUniqueId())!=s||s.closed)return;
            if(p.getLevel()!=s.pos.level||p.distanceSquared(new Vector3(s.pos.x,s.pos.y,s.pos.z))>64||p.addWindow(m)==-1){close(p);p.sendMessage("§cНе удалось открыть меню.");}
        },8);
    }
    private UpdateBlockPacket chest(Player p,int x,int y,int z){UpdateBlockPacket b=new UpdateBlockPacket();b.blockRuntimeId=GlobalBlockPalette.getOrCreateRuntimeId(p.protocol,BlockID.CHEST,0);b.flags=UpdateBlockPacket.FLAG_ALL_PRIORITY;b.x=x;b.y=y;b.z=z;return b;}
    private BlockEntityDataPacket chestTag(int x,int y,int z,int pair,boolean lead,String title)throws Exception{BlockEntityDataPacket b=new BlockEntityDataPacket();b.x=x;b.y=y;b.z=z;b.namedTag=NBTIO.write(new CompoundTag().putString("id",BlockEntity.CHEST).putInt("x",x).putInt("y",y).putInt("z",z).putString("CustomName",title).putInt("pairx",pair).putInt("pairz",z).putBoolean("pairlead",lead),ByteOrder.LITTLE_ENDIAN,true);return b;}
    private void restore(Player p,Session s){
        if(!p.isOnline()||p.getLevel()!=s.pos.level)return;
        for(int x=s.pos.x;x<=s.pos.x+1;x++){UpdateBlockPacket b=new UpdateBlockPacket();b.blockRuntimeId=GlobalBlockPalette.getOrCreateRuntimeId(p.protocol,s.pos.level.getBlock(new Vector3(x,s.pos.y,s.pos.z)).getFullId());b.flags=UpdateBlockPacket.FLAG_ALL_PRIORITY;b.x=x;b.y=s.pos.y;b.z=s.pos.z;p.dataPacket(b);}
    }
    public void close(Player p){Session s=sessions.remove(p.getUniqueId());if(s==null)return;s.closed=true;if(p.getWindowId(s.window)>=0)p.removeWindow(s.window);restore(p,s);cleanup(p);}
    private void click(Player p,Session s,int slot){
        if(s==null||s.closed||s.clicked)return;Button b=s.window.buttons.get(slot);if(b==null||b.action()==null)return;
        s.clicked=true;
        getServer().getScheduler().scheduleDelayedTask(this,()->{
            if(!p.isOnline()||sessions.get(p.getUniqueId())!=s)return;
            close(p);try{b.action().accept(p);}catch(RuntimeException e){getLogger().error("Menu action failed",e);p.sendMessage("§cОшибка меню.");}
        },1);
    }
    private Session active(Player p){Session s=sessions.get(p.getUniqueId());return s!=null&&!s.closed&&p.getWindowId(s.window)>=0?s:null;}
    private int chestSlot(ItemStackRequestSlotData data){return data!=null&&data.getContainer()==ContainerSlotType.LEVEL_ENTITY&&data.getSlot()>=0&&data.getSlot()<54?data.getSlot():-1;}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void stack(ItemStackRequestActionEvent e){
        Session s=active(e.getPlayer());if(s==null)return;
        e.setCancelled(true);int slot=-1;
        if(e.getAction() instanceof TransferItemStackRequestAction a)slot=chestSlot(a.getSource());
        else if(e.getAction() instanceof SwapAction a){slot=chestSlot(a.getSource());if(slot<0&&e.getPlayer().getCursorInventory().getItem(0).isNull())slot=chestSlot(a.getDestination());}
        if(slot>=0)click(e.getPlayer(),s,slot);
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void packet(DataPacketReceiveEvent e){
        if(!(e.getPacket() instanceof InventoryTransactionPacket packet))return;Session s=active(e.getPlayer());if(s==null)return;
        if(packet.transactionType!=InventoryTransactionPacket.TYPE_NORMAL&&packet.transactionType!=InventoryTransactionPacket.TYPE_MISMATCH)return;
        e.setCancelled(true);int wid=e.getPlayer().getWindowId(s.window);
        for(NetworkInventoryAction a:packet.actions)if(a!=null&&a.sourceType==NetworkInventoryAction.SOURCE_CONTAINER&&a.windowId==wid&&a.inventorySlot>=0&&a.inventorySlot<54&&marked(a.oldItem)){click(e.getPlayer(),s,a.inventorySlot);break;}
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
    @EventHandler public void quit(PlayerQuitEvent e){sessions.remove(e.getPlayer().getUniqueId());}
    @EventHandler public void teleport(PlayerTeleportEvent e){close(e.getPlayer());}
    @EventHandler public void death(PlayerDeathEvent e){close(e.getEntity());}
    @Override public void onDisable(){for(Player p:getServer().getOnlinePlayers().values())close(p);sessions.clear();}
    private Consumer<Player> command(String name){return p->getServer().dispatchCommand(p,name);}
    @Override public boolean onCommand(CommandSender sender,Command cmd,String label,String[] args){
        if(!(sender instanceof Player p))return true;
        open(p,"§5✦ NEXORA • МЕНЮ",List.of(
                new Button(10,388,"§aМагазин",command("shop"),"§7Покупка ресурсов"),
                new Button(12,266,"§6Скупщик",command("sell"),"§7Продажа ресурсов"),
                new Button(14,296,"§aФермер",command("farmer"),"§7Задания и награды"),
                new Button(16,54,"§eКиты",command("kit"),"§7Бесплатные наборы"),
                new Button(28,264,"§dДонат",command("donshop"),"§7Магазин косметики"),
                new Button(30,130,"§6Кейсы",command("cases"),"§7Бесплатные ключи за задания"),
                new Button(32,276,"§cPvP",command("pvprules"),"§7Боевой режим"),
                new Button(34,345,"§bКланы",command("clan"),"§7Управление кланом"),
                new Button(38,339,"§fПрофиль",command("rank"),"§7Ваш ранг и баланс"),
                new Button(40,345,"§aВарпы",command("warps"),"§7Телепорты"),
                new Button(48,381,"§bДом",command("home")),
                new Button(50,368,"§aRTP",command("rtp"))));
        return true;
    }
}
