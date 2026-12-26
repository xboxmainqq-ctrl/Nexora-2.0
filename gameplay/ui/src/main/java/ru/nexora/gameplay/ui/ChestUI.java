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
    // Nukkit may reply a second time to an acknowledgement for a server-closed window.
    private record ClosedWindow(int id,long expires){}
    private final Map<UUID,ClosedWindow> recentClosed=new HashMap<>();
    private static final class Session {final Pos pos; final Menu window;boolean closed,clicked;Session(Pos p,Menu m){pos=p;window=m;}}
    private final class Menu extends ContainerInventory {
        private final String label;private final Map<Integer,Button> buttons=new HashMap<>();
        Menu(String title,List<Button> list){
            super(null,InventoryType.DOUBLE_CHEST);label=title;
            list.forEach(b->{if(b.slot>=0&&b.slot<54)buttons.put(b.slot,b);});
            buttons.putIfAbsent(53,new Button(53,166,"§cЗакрыть",p->{},"§7Вернуться в игру"));
            if(!label.contains("ГЛАВНОЕ МЕНЮ"))buttons.putIfAbsent(49,new Button(49,399,"§dГлавное меню",command("menu"),"§7Все разделы NEXORA"));
            for(int i=0;i<54;i++){
                Button b=buttons.get(i);
                if(b==null){if(i<9||i>=45||i%9==0||i%9==8)setItem(i,icon(160,i==4||i==49?9:i%2==0?10:2,"§r ",List.of()),false);}
                else setItem(i,icon(b.icon(),0,b.name(),b.lore()),false);
            }
        }
        @Override public String getTitle(){return label;}
        @Override public void onOpen(Player p){
            Session s=sessions.get(p.getUniqueId());if(s==null||s.window!=this)return;
            viewers.add(p);ContainerOpenPacket pk=new ContainerOpenPacket();pk.windowId=p.getWindowId(this);pk.type=getType().getNetworkType();pk.x=s.pos.x;pk.y=s.pos.y;pk.z=s.pos.z;p.dataPacket(pk);sendContents(p);
        }
        @Override public void onClose(Player p){
            int id=p.getWindowId(this);
            if(id>=0&&p.getClosingWindowId()!=id&&p.getClosingWindowId()!=Integer.MAX_VALUE)
                recentClosed.put(p.getUniqueId(),new ClosedWindow(id,System.currentTimeMillis()+3000));
            super.onClose(p);Session s=sessions.get(p.getUniqueId());if(s!=null&&s.window==this){s.closed=true;restore(p,s);cleanup(p);}}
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
        title=theme(title);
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
        if(e.getPacket() instanceof ContainerClosePacket packet){
            Player p=e.getPlayer();ClosedWindow last=recentClosed.get(p.getUniqueId());
            if(last!=null){
                if(last.expires()<System.currentTimeMillis())recentClosed.remove(p.getUniqueId(),last);
                else if(last.id()==packet.windowId&&p.getWindowById(packet.windowId)==null){
                    recentClosed.remove(p.getUniqueId(),last);e.setCancelled(true);
                }
            }return;
        }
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
    @EventHandler public void quit(PlayerQuitEvent e){sessions.remove(e.getPlayer().getUniqueId());recentClosed.remove(e.getPlayer().getUniqueId());}
    @EventHandler public void teleport(PlayerTeleportEvent e){close(e.getPlayer());}
    @EventHandler public void death(PlayerDeathEvent e){close(e.getEntity());}
    @Override public void onDisable(){for(Player p:getServer().getOnlinePlayers().values())close(p);sessions.clear();recentClosed.clear();}
    public static String theme(String title){
        String text=title.replaceAll("§[0-9a-fk-orA-FK-OR]", "").replace("✦","").trim();
        if(text.startsWith("NEXORA"))text=text.substring(6).replaceFirst("^\\s*[•|]\\s*", "").trim();
        return "§5§lNEX§d§lORA §r§8» §f"+text;
    }
    private Consumer<Player> command(String name){return p->getServer().dispatchCommand(p,name);}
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
        if(!(sender instanceof Player p))return true;
        String name=cmd.getName();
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
                new Button(24,339,"§aПравила",command("rules"),"§7Правила честной игры")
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
        open(p,"ГЛАВНОЕ МЕНЮ",List.of(
                new Button(4,399,"§d§lДобро пожаловать!",null,"§7NEXORA • GRIEF","§7Выбери раздел ниже"),
                new Button(10,388,"§6Магазин",command("shop"),"§7Покупка ресурсов"),
                new Button(11,388,"§6Аукцион",command("ah"),"§7Торговля между игроками"),
                new Button(12,266,"§6Скупщик",command("sell"),"§7Продажа ресурсов"),
                new Button(14,296,"§aФермер",command("farmer"),"§7Урожай и награды"),
                new Button(15,340,"§dСпособности",command("perks"),"§7Права и донатные бонусы"),
                new Button(16,54,"§eКиты",command("kit"),"§7Бесплатные наборы"),
                new Button(20,340,"§dКвесты",command("quests"),"§7Начни свою историю"),
                new Button(21,276,"§cPvE • Охота",command("hunt"),"§7Контракты и бестиарий"),
                new Button(22,130,"§dКейсы",command("cases"),"§7Три вида кейсов"),
                new Button(23,388,"§6Подарок дня",command("daily"),"§7Ежедневная награда"),
                new Button(24,264,"§dДонат",command("donate"),"§7Валюта и предметы"),
                new Button(25,49,"§5Данжи",command("dungeon"),"§7Волны мобов и босс"),
                new Button(28,276,"§cPvP",command("pvprules"),"§7Боевой режим"),
                new Button(30,345,"§bКланы",command("clan"),"§7Управление и развитие клана"),
                new Button(31,399,"§6Топ игроков",command("top"),"§7Убийства и богатство"),
                new Button(32,339,"§fПрофиль",command("profile"),"§7Ранг, баланс, статистика"),
                new Button(33,130,"§dАрена событий",command("arenaevent"),"§7Физические ивенты"),
                new Button(34,347,"§aИвенты",command("event"),"§7Турниры и награды"),
                new Button(38,345,"§bВарпы",command("warps"),"§7Телепорты"),
                new Button(40,399,"§dСпавн",command("nexhub"),"§7Цитадель NEXORA"),
                new Button(42,340,"§bПутеводитель",command("guide"),"§7Как начать"),
                new Button(45,347,"§7Настройки",command("settings")),
                new Button(48,381,"§bДома",command("homes")),
                new Button(50,368,"§aRTP",command("rtp"))));
        return true;
    }
}
