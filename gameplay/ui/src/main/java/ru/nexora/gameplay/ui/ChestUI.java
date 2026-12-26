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
import ru.nexora.nukkit.NexoraPlugin;
import ru.nexora.nukkit.VisualTheme;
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
            buttons.putIfAbsent(53,new Button(53,166,"§c§lЗакрыть",p->{},"§7Вернуться в игру"));
            if(!label.contains("ГЛАВНОЕ МЕНЮ"))buttons.putIfAbsent(49,new Button(49,399,"§6§lГлавное меню",command("menu"),"§7Все разделы NEXORA"));
            for(int i=0;i<54;i++){
                Button b=buttons.get(i);
                if(b==null){if(i<9||i>=45||i%9==0||i%9==8)setItem(i,icon(160,i==0||i==8||i==45||i==53||i==4||i==49?4:i%3==0?15:10,"§r ",List.of()),false);}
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
        title=themed(p,title);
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
                new Button(24,339,"§aПравила",command("rules"),"§7Правила честной игры"),
                new Button(39,399,"§6Иконки ресурс-пака",command("uistyle"),"§7Нажми: включить / выключить","§7Если появляются квадраты")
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
                link(p,30,54,26,"§eКиты","kit","§7Бесплатные наборы"),
                link(p,32,340,4,"§dСпособности","perks","§7Бонусы привилегий")));
            case "travel" -> open(p,"ПУТЕШЕСТВИЯ",List.of(
                heading(p,345,20,"КАРТА МИРА","§7Выбери место назначения"),
                link(p,20,399,0,"§d§lЦитадель","spawn","§7Главный спавн"),
                link(p,22,368,20,"§aRTP","rtp","§7Случайная телепортация"),
                link(p,24,345,20,"§bВарпы","warps","§7Общественные точки"),
                link(p,30,381,9,"§bДома","homes","§7Личные точки"),
                link(p,32,340,12,"§eПутеводитель","guide","§7Как начать игру")));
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
                link(p,49,399,0,"§dНа спавн","spawn"),
                link(p,50,54,26,"§eКиты","kit")));
        }
        return true;
    }
}
