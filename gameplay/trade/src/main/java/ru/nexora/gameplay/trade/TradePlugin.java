package ru.nexora.gameplay.trade;

import cn.nukkit.Player;
import cn.nukkit.command.*;
import cn.nukkit.event.*;
import cn.nukkit.event.player.*;
import cn.nukkit.item.Item;
import cn.nukkit.plugin.PluginBase;
import ru.nexora.gameplay.ui.ChestUI;
import ru.nexora.gameplay.pvp.PvpPlugin;
import ru.nexora.nukkit.NexoraPlugin;
import java.nio.file.*;
import java.nio.channels.FileChannel;
import java.util.*;
import java.io.*;
import static ru.nexora.gameplay.trade.TradeCatalog.*;
import static ru.nexora.gameplay.trade.InventoryPlan.*;

public final class TradePlugin extends PluginBase implements Listener {
    private NexoraPlugin core;private PvpPlugin pvp;private ChestUI ui;private BuyerRepository buyer;private volatile boolean active;
    private Map<String,Product> products=Map.of();
    private final Set<UUID> busy=new HashSet<>();
    private final Map<UUID,Quote> quotes=new HashMap<>();
    private final TradeNavigation navigation=new TradeNavigation();
    private final Properties pending=new Properties();private Path journal;
    private record Quote(String id,boolean buying,List<Line> lines,long total,boolean bulk,Category category,String request,long expires){
        int count(){return lines.stream().mapToInt(Line::quantity).sum();}
    }
    private static final String PREFIX="§5§lNEXORA §r§8» §r";
    private static final int PAGE=TradeNavigation.GUI_PAGE;
    @Override public void onEnable(){
        core=(NexoraPlugin)getServer().getPluginManager().getPlugin("NEXORA");
        pvp=(PvpPlugin)getServer().getPluginManager().getPlugin("NEXORA_PvP");
        ui=(ChestUI)getServer().getPluginManager().getPlugin("NEXORA_UI");
        saveDefaultConfig();journal=getDataFolder().toPath().resolve("pending-trades.properties");
        try{
            if(Files.exists(journal))try(Reader r=Files.newBufferedReader(journal)){pending.load(r);}
            buyer=new BuyerRepository(core.gameplayDatabase());buyer.initialize().get(15,java.util.concurrent.TimeUnit.SECONDS);
            products=TradeCatalog.load(getConfig(),m->getLogger().warning(m));
        }catch(Exception e){getLogger().error("Trade initialization failed",e);getServer().getPluginManager().disablePlugin(this);return;}
        active=true;getServer().getPluginManager().registerEvents(this,this);
        getServer().getScheduler().scheduleRepeatingTask(this,()->quotes.values().removeIf(q->q.expires<System.currentTimeMillis()),100);
        int buy=(int)products.values().stream().filter(p->p.buy()>0).count(),sell=(int)products.values().stream().filter(p->p.sell()>0).count();
        getLogger().info("NEXORA Trade 0.8 ready: "+products.size()+" products, "+buy+" buy, "+sell+" sell; pending review: "+pending.size());
    }
    private void msg(Player p,String s){p.sendMessage(PREFIX+s);}
    private boolean journal(String key,String value){
        String previous=(String)pending.get(key);
        if(value==null)pending.remove(key);else pending.setProperty(key,value);
        Path temp=journal.resolveSibling("pending.tmp");
        try{
            Files.createDirectories(journal.getParent());
            try(Writer w=Files.newBufferedWriter(temp)){pending.store(w,"Unresolved trades; verify inventory and NEXORA ledger before manual compensation.");}
            try(FileChannel channel=FileChannel.open(temp,StandardOpenOption.WRITE)){channel.force(true);}
            try{Files.move(temp,journal,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);}catch(AtomicMoveNotSupportedException e){Files.move(temp,journal,StandardCopyOption.REPLACE_EXISTING);}
            return true;
        }catch(IOException e){if(previous==null)pending.remove(key);else pending.setProperty(key,previous);getLogger().error("Cannot persist trade journal",e);return false;}
    }
    private boolean unresolved(UUID player){
        String match=" "+player+" ";
        return pending.values().stream().map(String::valueOf).anyMatch(value->value.contains(match));
    }
    private Access access(Player p){return new Access(){
        public Item get(int slot){return p.getInventory().getItem(slot);}
        public boolean set(int slot,Item i){return p.getInventory().setItem(slot,i);}
    };}
    private Collection<Product> available(Player p,boolean buy,Category category){
        return products.values().stream().filter(x->x.available(buy)&&x.supports(p.protocol)&&(category==null||x.category()==category)).toList();
    }
    private boolean allowed(Player p){
        return active&&p!=null&&p.isOnline()&&p.isAlive()&&p.isSurvival()&&p.getLevel()!=null&&!pvp.inCombat(p)&&
            !Set.of("nexora_dungeon","nexora_event_arena").contains(p.getLevel().getFolderName());
    }
    private int count(Player p,Product product){return InventoryPlan.count(snapshot(access(p)),product);}
    private void categories(Player p,boolean buy){
        List<ChestUI.Button> buttons=new ArrayList<>();
        int[] slots={10,12,14,16,19,21,23,25,28,30,32,34,40};
        int index=0;
        for(Category category:Category.values()){
            int n=available(p,buy,category).size();if(n==0)continue;
            buttons.add(new ChestUI.Button(slots[index++],category.icon,"§d"+category.title,r->catalog(r,buy,category,0),"§7Товаров: §f"+n,buy?"§7Купить ресурсы":"§7Сдать ресурсы","§8Текст: /"+command(buy)+" "+TradeNavigation.id(category)));
        }
        buttons.add(new ChestUI.Button(4,buy?388:266,buy?"§dМагазин NEXORA":"§6Скупщик NEXORA",null,"§7Выбирай категорию","§7Всего: §f"+available(p,buy,null).size()));
        buttons.add(new ChestUI.Button(45,262,buy?"§6К скупщику":"§dВ магазин",r->categories(r,!buy)));
        if(!buy){
            buttons.add(new ChestUI.Button(38,54,"§aПродать всё",r->bulk(r,null,true),"§7Только подходящие обычные предметы","§7С точным подтверждением суммы"));
            buttons.add(new ChestUI.Button(42,340,"§bПрофиль поставщика",r->stats(r,false),"§7Сданные предметы, звание, заработок"));
        }else buttons.add(new ChestUI.Button(38,345,"§7Поиск и ID",r->list(r,true,null,0),"§7/shop find <название или ID>"));
        p.sendMessage("§7Если сундук не реагирует: §f/"+command(buy)+" categories §7или §f/"+command(buy)+" blocks");
        ui.open(p,buy?"§5✦ NEXORA • МАГАЗИН":"§6✦ NEXORA • СКУПЩИК",buttons);
    }
    private void catalog(Player p,boolean buy,Category category,int requested){
        List<Product> list=new ArrayList<>(available(p,buy,category));int max=TradeNavigation.maxPage(list.size(),PAGE),page=TradeNavigation.clamp(requested,list.size(),PAGE);
        navigation.rememberGui(p.getUniqueId(),buy,category,page,list.size());
        List<ChestUI.Button> b=new ArrayList<>();
        b.add(new ChestUI.Button(4,category.icon,"§d"+category.title+" §f"+(page+1)+"/"+(max+1),null,"§7Товаров: "+list.size(),"§8Текст: /"+command(buy)+" "+TradeNavigation.id(category)));
        for(int i=page*PAGE;i<Math.min(list.size(),(page+1)*PAGE);i++){
            int index=i-page*PAGE,slot=10+index/7*9+index%7;Product item=list.get(i);
            b.add(new ChestUI.Button(slot,item.item(1),"§f"+item.name(),q->quantity(q,buy,item,category,page),
                "§6"+(buy?item.buy():item.sell())+" монет за шт.",
                buy?"§7Нажми и выбери количество":"§7В инвентаре: §f"+count(p,item),"§8ID: "+item.key()));
        }
        if(page>0)b.add(new ChestUI.Button(46,262,"§7Предыдущая",r->catalog(r,buy,category,page-1)));
        if(page<max)b.add(new ChestUI.Button(52,262,"§aСледующая",r->catalog(r,buy,category,page+1)));
        b.add(new ChestUI.Button(45,339,"§7Все категории",r->categories(r,buy)));
        if(!buy)b.add(new ChestUI.Button(51,54,"§aСдать категорию",r->bulk(r,category,true),"§7Подтверди список и сумму"));
        ui.open(p,(buy?"§5МАГАЗИН • ":"§6СКУПЩИК • ")+category.title,b);
    }
    private void quantity(Player p,boolean buy,Product product,Category category,int page){
        List<ChestUI.Button> b=new ArrayList<>();int stock=count(p,product);
        b.add(new ChestUI.Button(13,product.item(1),"§d"+product.name(),null,"§6"+(buy?product.buy():product.sell())+" монет за шт.","§7В инвентаре: "+stock,"§8Текст: /"+command(buy)+" item "+product.key()));
        int[] numbers=buy&&product.template().getMaxStackSize()==1?new int[]{1,2,4,8,16}:new int[]{1,8,16,32,64};
        for(int i=0;i<numbers.length;i++){
            int n=numbers[i];boolean valid=buy||stock>=n;
            b.add(new ChestUI.Button(20+i,product.item(1),(valid?"§f":"§7")+"×"+n,r->quoteProduct(r,buy,product,n,category,page,true),
                "§6"+(long)n*(buy?product.buy():product.sell())+" монет",valid?"§7Проверить и подтвердить":"§cНедостаточно в инвентаре"));
        }
        if(!buy)b.add(new ChestUI.Button(31,54,"§aВсе "+stock+" шт.",r->quoteProduct(r,false,product,stock,category,page,true),"§7Сдать только этот товар"));
        b.add(new ChestUI.Button(45,262,"§7Назад",r->catalog(r,buy,category,page)));
        ui.open(p,buy?"§5ПОКУПКА":"§6ПРОДАЖА",b);
    }
    private Quote newQuote(Player p,boolean buy,List<Line> lines,boolean bulk,Category category,String request){
        long total=0;for(Line l:lines)total+=(long)l.quantity()*(buy?l.product().buy():l.product().sell());
        Quote q=new Quote(UUID.randomUUID().toString(),buy,List.copyOf(lines),total,bulk,category,request,System.currentTimeMillis()+45_000);
        quotes.put(p.getUniqueId(),q);return q;
    }
    private void quoteProduct(Player p,boolean buy,Product product,int qty,Category category,int page,boolean menu){
        quoteProduct(p,buy,product,qty,category,page,menu,product.key()+" "+qty);
    }
    private void quoteProduct(Player p,boolean buy,Product product,int qty,Category category,int page,boolean menu,String request){
        if(!allowed(p)){msg(p,"§cСделки доступны в выживании, вне боя и арен.");return;}
        if(unresolved(p.getUniqueId())||busy.contains(p.getUniqueId())){msg(p,"§eДождись завершения предыдущей операции или обратись к администратору.");return;}
        if(!product.available(buy)||!product.supports(p.protocol)||qty<1||qty>(buy?64:MAX_QUANTITY)){
            msg(p,"§eНеверное количество/товар. Выбери доступный товар.");return;
        }
        Item[] inventory=snapshot(access(p));List<Line> lines=List.of(new Line(product,qty));
        if((buy?InventoryPlan.buy(inventory,product,qty):InventoryPlan.sell(inventory,lines))==null){msg(p,"§eНедостаточно места или подходящих ресурсов.");return;}
        Quote q=newQuote(p,buy,lines,false,category,request);showQuote(p,q,0,menu);
    }
    private void bulk(Player p,Category category,boolean menu){
        if(!allowed(p)){msg(p,"§cСделки доступны в выживании, вне боя и арен.");return;}
        if(unresolved(p.getUniqueId())||busy.contains(p.getUniqueId())){msg(p,"§eДождись завершения предыдущей операции или обратись к администратору.");return;}
        List<Line> lines=InventoryPlan.all(snapshot(access(p)),available(p,false,category));
        if(lines.isEmpty()){msg(p,"§eНет подходящих товаров для продажи.");return;}
        Quote q=newQuote(p,false,lines,true,category,category==null?"all":"all "+category.name().toLowerCase(Locale.ROOT));showQuote(p,q,0,menu);
    }
    private void showQuote(Player p,Quote q,int requestedPage,boolean menu){
        if(quotes.get(p.getUniqueId())!=q||q.expires()<System.currentTimeMillis()){msg(p,"§eПодтверждение устарело.");return;}
        int max=Math.max(0,(q.lines().size()-1)/PAGE),page=Math.clamp(requestedPage,0,max);
        String action=q.buying()?"Потратить":"Получить";
        msg(p,"§f"+(q.buying()?"Покупка":"Продажа")+" §b"+q.count()+" шт. §7("+q.lines().size()+" видов) §8| §6"+action+": "+q.total()+" монет");
        if(!menu){
            for(Line line:q.lines().subList(page*PAGE,Math.min(q.lines().size(),(page+1)*PAGE)))p.sendMessage("§7"+line.product().name()+" ×"+line.quantity()+" §6"+(long)line.quantity()*(q.buying()?line.product().buy():line.product().sell()));
            p.sendMessage("§7Подтвердить за 45 сек: §f/"+(q.buying()?"shop":"sell")+" "+q.request()+" confirm");
            if(page<max)p.sendMessage("§7Ещё строки: §f/"+(q.buying()?"shop":"sell")+" quote "+(page+2));
            return;
        }
        List<ChestUI.Button> b=new ArrayList<>();
        b.add(new ChestUI.Button(4,266,"§6"+action+": "+q.total()+" монет",null,"§f"+q.count()+" предметов, "+q.lines().size()+" видов","§7Подтверждение действительно 45 сек."));
        for(int i=page*PAGE;i<Math.min(q.lines().size(),(page+1)*PAGE);i++){
            Line l=q.lines().get(i);int index=i-page*PAGE,slot=10+index/7*9+index%7;
            b.add(new ChestUI.Button(slot,l.product().item(1),"§f"+l.product().name()+" ×"+l.quantity(),null,"§6"+(long)l.quantity()*(q.buying()?l.product().buy():l.product().sell())+" монет"));
        }
        if(page>0)b.add(new ChestUI.Button(46,262,"§7Предыдущая",r->showQuote(r,q,page-1,true)));
        if(page<max)b.add(new ChestUI.Button(52,262,"§aСледующая",r->showQuote(r,q,page+1,true)));
        b.add(new ChestUI.Button(47,388,"§a§lПОДТВЕРДИТЬ",r->execute(r,q),"§6"+action+": "+q.total()+" монет","§fВсе "+q.count()+" предметов"));
        b.add(new ChestUI.Button(51,166,"§cОтмена",r->{quotes.remove(r.getUniqueId(),q);if(q.category()!=null)catalog(r,q.buying(),q.category(),0);else categories(r,q.buying());}));
        p.sendMessage("§7Если меню не открылось: §f/"+(q.buying()?"shop":"sell")+" "+q.request()+" confirm");
        ui.open(p,q.buying()?"§5ПОДТВЕРДИ ПОКУПКУ":"§6ПОДТВЕРДИ ПРОДАЖУ",b);
    }
    private boolean sameLines(List<Line> a,List<Line> b){
        if(a.size()!=b.size())return false;
        for(int i=0;i<a.size();i++)if(!a.get(i).product().key().equals(b.get(i).product().key())||a.get(i).quantity()!=b.get(i).quantity())return false;
        return true;
    }
    private void execute(Player p,Quote q){
        UUID id=p.getUniqueId();
        if(q.expires()<System.currentTimeMillis()||!quotes.remove(id,q)){msg(p,"§eПодтверждение устарело.");return;}
        if(!allowed(p)){msg(p,"§cСделки доступны в выживании, вне боя и арен.");return;}
        if(unresolved(id)||!busy.add(id)){msg(p,"§eПредыдущая операция требует проверки.");return;}
        Item[] inventory=snapshot(access(p));
        if(q.bulk()&&!sameLines(q.lines(),InventoryPlan.all(inventory,available(p,false,q.category())))){
            busy.remove(id);msg(p,"§eИнвентарь изменился. Получи новый расчёт.");return;
        }
        var first=q.lines().getFirst();InventoryPlan plan=q.buying()?InventoryPlan.buy(inventory,first.product(),first.quantity()):InventoryPlan.sell(inventory,q.lines());
        if(plan==null){busy.remove(id);msg(p,"§eНедостаточно места или предметов.");return;}
        String order=q.id();String detail=q.bulk()?"bulk["+String.join(",",q.lines().stream().map(l->l.product().key()+":"+l.quantity()).toList())+"]":first.product().key();
        String meta=id+" "+(q.buying()?"BUY":"SELL")+" "+detail+" "+q.count()+" "+q.total();
        if(!journal(order,"PREPARED "+meta)){busy.remove(id);msg(p,"§cОшибка журнала, торговля отменена.");return;}
        if(q.buying())purchase(p,q,meta);
        else sale(p,q,plan,meta);
    }
    private void purchase(Player p,Quote q,String meta){
        UUID id=p.getUniqueId();String order=q.id();
        core.adjustGameplayBalance(id,-q.total(),"SHOP_BUY:"+order).whenComplete((ok,error)->main(()->{
            Player current=getServer().getPlayer(id).orElse(null);
            if(error!=null){
                Throwable cause=error;while(cause.getCause()!=null)cause=cause.getCause();
                if(cause instanceof IllegalStateException&&"Insufficient funds or profile unavailable".equals(cause.getMessage()))journal(order,null);
                else getLogger().warning("Pending purchase "+order+" needs ledger review: "+error);
                busy.remove(id);if(current!=null)msg(current,"§cПокупка не выполнена, проверь баланс.");return;
            }
            Line line=q.lines().getFirst();
            InventoryPlan plan=allowed(current)&&line.product().supports(current.protocol)?InventoryPlan.buy(snapshot(access(current)),line.product(),line.quantity()):null;
            if(plan==null){refund(id,q,meta);return;}
            if(!journal(order,"DEBITED_DELIVERY_UNCERTAIN "+meta)){busy.remove(id);msg(current,"§cПокупка требует проверки администратором: "+order);return;}
            Outcome completed=plan.apply(access(current));
            if(completed==Outcome.NO_CHANGE){refund(id,q,meta);return;}
            if(completed!=Outcome.SUCCESS){busy.remove(id);msg(current,"§cПокупка требует проверки администратором: "+order);return;}
            try{
                current.save(false);
                finish(id,order,null,"§aКуплено: "+line.product().name()+" ×"+line.quantity()+" §6−"+q.total()+" монет");
            }catch(RuntimeException e){busy.remove(id);getLogger().error("Purchase needs manual review "+order,e);msg(current,"§cПокупка требует проверки: "+order);}
        }));
    }
    private void refund(UUID id,Quote q,String meta){
        journal(q.id(),"DEBITED_REFUND_UNCERTAIN "+meta);
        core.adjustGameplayBalance(id,q.total(),"SHOP_REFUND:"+q.id()).whenComplete((r,x)->main(()->finish(id,q.id(),x,"§eПокупка отменена, деньги возвращены.")));
    }
    private void sale(Player p,Quote q,InventoryPlan plan,String meta){
        UUID id=p.getUniqueId();String order=q.id();
        if(!journal(order,"REMOVAL_CREDIT_UNCERTAIN "+meta)){busy.remove(id);journal(order,null);msg(p,"§cПродажа отменена: ошибка журнала.");return;}
        Outcome outcome=plan.apply(access(p));
        if(outcome==Outcome.NO_CHANGE){busy.remove(id);journal(order,null);msg(p,"§eИнвентарь изменился, продажа отменена.");return;}
        if(outcome!=Outcome.SUCCESS){busy.remove(id);msg(p,"§cПродажа требует проверки: "+order);return;}
        try{
            p.save(false);
            if(!journal(order,"REMOVED_CREDIT_UNCERTAIN "+meta)){busy.remove(id);msg(p,"§cПродажа требует проверки: "+order);return;}
            List<BuyerRepository.Sale> sales=q.lines().stream().map(l->new BuyerRepository.Sale(l.product().category(),l.quantity(),(long)l.quantity()*l.product().sell())).toList();
            buyer.credit(id,order,sales).whenComplete((ok,error)->main(()->{
                Player current=getServer().getPlayer(id).orElse(null);if(error==null&&current!=null)core.refreshPlayerHud(current);
                finish(id,order,error,"§aПродано: "+q.count()+" шт. §6+"+q.total()+" монет");
            }));
        }catch(RuntimeException error){busy.remove(id);getLogger().error("Sale requires manual review "+order,error);msg(p,"§cПродажа требует проверки: "+order);}
    }
    private void finish(UUID id,String order,Throwable error,String message){
        busy.remove(id);Player p=getServer().getPlayer(id).orElse(null);
        if(error!=null){getLogger().error("Trade requires manual review "+order,error);if(p!=null)msg(p,"§cОперация требует проверки: "+order);return;}
        if(!journal(order,null))getLogger().warning("Completed trade left in journal: "+order);
        if(p!=null)msg(p,message);
    }
    private void stats(Player p,boolean text){
        UUID id=p.getUniqueId();buyer.read(id).whenComplete((profile,error)->main(()->{
            Player q=getServer().getPlayer(id).orElse(null);if(q==null)return;
            if(error!=null){msg(q,"§cПрофиль поставщика недоступен.");return;}
            String title="§d"+profile.title()+" §7| §f"+profile.quantity()+" шт. §6"+profile.earned()+" монет";
            if(text){msg(q,title);for(var e:profile.categories().entrySet())q.sendMessage("§7"+e.getKey().title+" §f"+e.getValue().quantity()+" шт. §6"+e.getValue().earned()+" монет");return;}
            List<ChestUI.Button> b=new ArrayList<>();
            b.add(new ChestUI.Button(4,340,title,null,"§7Звание декоративное, не меняет цены.","§7Новичок → Торговец → Поставщик → Оптовик → Мастер"));
            int[] slots={10,12,14,16,19,21,23,25,28,30,32,34,40};int index=0;
            for(Category category:Category.values()){
                var s=profile.categories().getOrDefault(category,new BuyerRepository.Stats(0,0,0));
                b.add(new ChestUI.Button(slots[index++],category.icon,"§d"+category.title,null,"§7Сдано: §f"+s.quantity()+" шт.","§7Заработок: §6"+s.earned()+" монет"));
            }
            b.add(new ChestUI.Button(45,262,"§7Назад",r->categories(r,false)));
            ui.open(q,"§6ПРОФИЛЬ ПОСТАВЩИКА",b);
        }));
    }
    private static String command(boolean buying){return buying?"shop":"buyer";}
    private void list(Player p,boolean buy,Category category,int requested){
        String cmd=command(buy);
        if(category==null){
            msg(p,"§7Категории (введи §f/"+cmd+" <ID>§7):");
            for(Category c:Category.values()){int n=available(p,buy,c).size();if(n>0)p.sendMessage("§d"+TradeNavigation.id(c)+" §f"+c.title+" §7("+n+")");}
            p.sendMessage("§7Пример: §f/"+cmd+" blocks §7или §f/"+cmd+" blocks page 2");
            return;
        }
        List<Product> matches=new ArrayList<>(available(p,buy,category));
        TradeNavigation.Browse browse=navigation.remember(p.getUniqueId(),buy,category,requested,matches.size());
        int page=browse.page(),max=TradeNavigation.maxPage(matches.size(),TradeNavigation.TEXT_PAGE);
        msg(p,"§d"+category.title+" §7"+(page+1)+"/"+(max+1)+" §8| §7Товаров: "+matches.size());
        int start=page*TradeNavigation.TEXT_PAGE;
        for(Product a:matches.subList(start,Math.min(matches.size(),start+TradeNavigation.TEXT_PAGE)))p.sendMessage("§b"+a.key()+" §f"+a.name()+" §6"+(buy?a.buy():a.sell())+" монет/шт.");
        if(matches.isEmpty())p.sendMessage("§7В этом разделе нет доступных товаров.");
        String previous=page>0?"§f/"+cmd+" prev §7←  ":"";
        String next=page<max?"§f/"+cmd+" next §7→":"";
        if(!previous.isEmpty()||!next.isEmpty())p.sendMessage(previous+next);
        p.sendMessage("§7Количество: §f/"+cmd+" item <ID> §8| §7Категории: §f/"+cmd+" categories");
    }
    private void adjacent(Player p,boolean buy,int direction){
        TradeNavigation.Browse browse=navigation.current(p.getUniqueId(),buy);
        if(browse==null){list(p,buy,null,0);return;}
        int page=navigation.adjacent(browse,direction,available(p,buy,browse.category()).size());
        list(p,buy,browse.category(),page);
    }
    private void detail(Player p,boolean buy,String key,boolean gui){
        Product product=products.get(key.toLowerCase(Locale.ROOT));String cmd=command(buy);
        if(product==null||!product.available(buy)||!product.supports(p.protocol)){
            msg(p,"§cЭтот товар недоступен. §7/"+cmd+" find <название>");return;
        }
        if(gui){quantity(p,buy,product,product.category(),0);return;}
        int stock=count(p,product);
        msg(p,"§f"+product.name()+" §8("+product.key()+") §6"+(buy?product.buy():product.sell())+" монет/шт.");
        p.sendMessage("§7В инвентаре подходящих: §f"+stock);
        p.sendMessage("§7Выбери количество: §f/"+cmd+" "+product.key()+" "+(buy?"1–64":"1–"+MAX_QUANTITY));
        if(!buy)p.sendMessage("§7Сдать весь этот товар: §f/"+cmd+" "+product.key()+" all");
        p.sendMessage("§7Сначала расчёт, затем повтори ту же команду с §fconfirm§7. Деньги и вещи не меняются без подтверждения.");
        p.sendMessage("§7Назад в раздел: §f/"+cmd+" "+TradeNavigation.id(product.category()));
    }
    @Override public boolean onCommand(CommandSender sender,Command command,String label,String[] args){
        if(command.getName().equals("tradeadmin")){
            if(!sender.hasPermission("nexora.trade.admin"))return true;
            if(args.length==1&&args[0].equalsIgnoreCase("status")){
                int proto=cn.nukkit.network.protocol.ProtocolInfo.v1_26_60;
                long supported=products.values().stream().filter(x->x.supports(proto)).count();
                sender.sendMessage("NEXORA Trade 0.8: каталог "+products.size()+", Bedrock 1.26.60: "+supported+", на проверке: "+pending.size());
                for(Category cat:Category.values()){
                    long b=products.values().stream().filter(x->x.category()==cat&&x.buy()>0&&x.supports(proto)).count();
                    long s=products.values().stream().filter(x->x.category()==cat&&x.sell()>0&&x.supports(proto)).count();
                    sender.sendMessage(cat.name().toLowerCase(Locale.ROOT)+": магазин "+b+", скупщик "+s);
                }
                return true;
            }
            sender.sendMessage("§eНезавершённых операций: "+pending.size());for(String key:pending.stringPropertyNames())sender.sendMessage(key+" "+pending.getProperty(key));return true;
        }
        if(!(sender instanceof Player p)){sender.sendMessage("NEXORA Trade: "+products.size()+" products / "+pending.size()+" pending.");return true;}
        if(!active)return true;
        boolean buy=command.getName().equals("shop");
        if(args.length==0){categories(p,buy);return true;}
        String head=args[0].toLowerCase(Locale.ROOT);
        if(head.equals("stats")&&!buy){stats(p,true);return true;}
        if(Set.of("categories","text","категории").contains(head)&&args.length==1){list(p,buy,null,0);return true;}
        if(Set.of("next","prev","previous","далее","назад").contains(head)&&args.length==1){
            adjacent(p,buy,head.equals("next")||head.equals("далее")?1:-1);return true;
        }
        if(head.equals("list")){
            if(args.length==1){list(p,buy,null,0);return true;}
            Category c=TradeNavigation.category(args[1]);Integer page=TradeNavigation.page(args.length==3?args[2]:null);
            if(args.length>3||c==null||page==null){msg(p,"§7/"+command(buy)+" list <категория> [страница]");if(c==null)list(p,buy,null,0);return true;}
            list(p,buy,c,page);return true;
        }
        if(head.equals("gui")){
            if(args.length==1){categories(p,buy);return true;}
            if(args.length==3&&args[1].equalsIgnoreCase("item")){detail(p,buy,args[2],true);return true;}
            Category c=TradeNavigation.category(args[1]);Integer page=TradeNavigation.page(args.length==3?args[2]:null);
            if(args.length>3||c==null||page==null){msg(p,"§7/"+command(buy)+" gui <категория> [страница]");return true;}
            catalog(p,buy,c,page);return true;
        }
        if(Set.of("item","quantity","товар").contains(head)&&args.length==2){detail(p,buy,args[1],false);return true;}
        if(head.equals("find")&&args.length>=2){
            String term=String.join(" ",Arrays.copyOfRange(args,1,args.length)).toLowerCase(Locale.ROOT);
            List<Product> found=available(p,buy,null).stream().filter(x->x.key().contains(term)||x.name().toLowerCase(Locale.ROOT).contains(term)).limit(20).toList();
            msg(p,"§7Найдено: "+found.size()+" (до 20)");for(Product x:found)p.sendMessage("§b"+x.key()+" §f"+x.name()+" §6"+(buy?x.buy():x.sell()));return true;
        }
        if(head.equals("quote")){
            Quote q=quotes.get(p.getUniqueId());int page=0;try{if(args.length>1)page=Integer.parseInt(args[1])-1;}catch(NumberFormatException ignored){}
            if(q!=null&&q.buying()==buy)showQuote(p,q,page,false);else msg(p,"§7Нет активного расчёта.");return true;
        }
        boolean confirm=args[args.length-1].equalsIgnoreCase("confirm");
        String request=String.join(" ",Arrays.copyOf(args,confirm?args.length-1:args.length)).toLowerCase(Locale.ROOT);
        if(confirm){
            Quote q=quotes.get(p.getUniqueId());
            if(q==null||q.buying()!=buy||!q.request().equals(request)){msg(p,"§eСначала получи расчёт этой операции без слова confirm.");return true;}
            execute(p,q);return true;
        }
        if(!buy&&head.equals("all")){
            Category category=args.length==2?TradeNavigation.category(args[1]):null;
            if(args.length>2||args.length==2&&category==null){msg(p,"§7/sell all [категория]");return true;}
            bulk(p,category,false);return true;
        }
        TradeNavigation.Route browse=TradeNavigation.direct(args,products.keySet());
        if(browse!=null){
            if(!browse.valid())msg(p,"§7/"+command(buy)+" "+TradeNavigation.id(browse.category())+" page <номер>");
            else list(p,buy,browse.category(),browse.page());
            return true;
        }
        Product product=products.get(head);
        if(args.length==1&&product!=null){detail(p,buy,head,false);return true;}
        if(args.length!=2||product==null){msg(p,"§7/"+command(buy)+" categories — список категорий; /"+command(buy)+" find <название>");return true;}
        try{
            int qty=!buy&&args[1].equalsIgnoreCase("all")?count(p,product):Integer.parseInt(args[1]);
            String normalized=head+" "+(!buy&&args[1].equalsIgnoreCase("all")?"all":qty);
            quoteProduct(p,buy,product,qty,product.category(),0,false,normalized);
        }catch(NumberFormatException e){msg(p,"§cВведите количество или all для продажи.");}
        return true;
    }
    @EventHandler public void quit(PlayerQuitEvent e){UUID id=e.getPlayer().getUniqueId();quotes.remove(id);navigation.clear(id);}
    private void main(Runnable r){if(active)try{getServer().getScheduler().scheduleTask(this,r);}catch(RuntimeException ignored){}}
    @Override public void onDisable(){active=false;quotes.clear();navigation.clear();}
}
