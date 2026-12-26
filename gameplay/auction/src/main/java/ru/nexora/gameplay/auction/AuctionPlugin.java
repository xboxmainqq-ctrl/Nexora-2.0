package ru.nexora.gameplay.auction;

import cn.nukkit.Player;
import cn.nukkit.command.*;
import cn.nukkit.event.*;
import cn.nukkit.event.player.PlayerQuitEvent;
import cn.nukkit.item.Item;
import cn.nukkit.plugin.PluginBase;
import ru.nexora.gameplay.ui.ChestUI;
import ru.nexora.gameplay.pvp.PvpPlugin;
import ru.nexora.nukkit.NexoraPlugin;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;
import java.io.IOException;
import static ru.nexora.gameplay.auction.AuctionRepository.*;

public final class AuctionPlugin extends PluginBase implements Listener {
    private NexoraPlugin core;private ChestUI ui;private PvpPlugin pvp;
    private AuctionRepository repo;private Limits limits;
    private volatile boolean active;
    private final Set<UUID> busy=new HashSet<>();
    private final Map<UUID,Long> lastBrowse=new HashMap<>();
    private final Set<CompletableFuture<?>> writes=ConcurrentHashMap.newKeySet();
    private CompletableFuture<?> timer=CompletableFuture.completedFuture(null);
    private final int[] slots={10,11,12,13,14,15,16,19,20,21,22,23,24,25,28,29,30,31,32,33,34,37,38,39,40,41,42,43};

    @Override public void onEnable(){
        core=(NexoraPlugin)getServer().getPluginManager().getPlugin("NEXORA");
        ui=(ChestUI)getServer().getPluginManager().getPlugin("NEXORA_UI");
        pvp=(PvpPlugin)getServer().getPluginManager().getPlugin("NEXORA_PvP");
        saveDefaultConfig();
        limits=new Limits(getConfig().getInt("tax-percent",5),getConfig().getInt("listing-hours",48),getConfig().getInt("max-listings-per-player",10),
            getConfig().getInt("max-open-listings",1000),getConfig().getInt("max-pending-per-player",30),getConfig().getLong("max-price",10000000));
        try{repo=new AuctionRepository(core.gameplayDatabase(),limits);repo.initialize().get(15,TimeUnit.SECONDS);repo.expire().get(15,TimeUnit.SECONDS);}
        catch(Exception e){getLogger().error("Auction SQL initialization failed",e);getServer().getPluginManager().disablePlugin(this);return;}
        active=true;getServer().getPluginManager().registerEvents(this,this);
        getServer().getScheduler().scheduleRepeatingTask(this,()->{
            if(timer.isDone())timer=repo.expire().exceptionally(e->{getLogger().error("Auction expiry failed",e);return 0;});
        },1200);
        getLogger().info("NEXORA Auction ready: item escrow, offline sellers, tax="+limits.tax()+"%");
    }
    @Override public void onDisable(){
        active=false;
        // Never re-run a partially completed inventory operation during shutdown.
        try{CompletableFuture.allOf(writes.toArray(CompletableFuture[]::new)).get(10,TimeUnit.SECONDS);}
        catch(Exception e){getLogger().warning("Pending auction SQL operations may require review");}
        busy.clear();lastBrowse.clear();
    }
    @EventHandler public void quit(PlayerQuitEvent e){lastBrowse.remove(e.getPlayer().getUniqueId());}
    private void main(Runnable r){if(active)try{getServer().getScheduler().scheduleTask(this,r);}catch(RuntimeException ignored){}}
    private <T> void track(CompletableFuture<T> f,BiConsumer<T,Throwable> done){
        writes.add(f);f.whenComplete((v,e)->{writes.remove(f);main(()->done.accept(v,e));});
    }
    private Player player(UUID id){return getServer().getPlayer(id).orElse(null);}
    private void msg(Player p,String text){if(p!=null&&p.isOnline())p.sendMessage("§5§lNEXORA §r§8» §r"+text);}
    private boolean allowed(Player p){
        if(p==null||!p.isOnline()||!p.isAlive()||!p.isSurvival()||pvp.inCombat(p)||p.getLevel()==null)return false;
        String world=p.getLevel().getFolderName().toLowerCase(Locale.ROOT);
        return !world.startsWith("nexora_dungeon")&&!world.startsWith("nexora_event_arena")&&!world.startsWith("nexora_arenaevent");
    }
    private boolean start(Player p){if(!allowed(p)||!getServer().shouldSavePlayerData()){msg(p,"§cАукцион недоступен в бою, данже, арене, вне выживания или при отключённом сохранении.");return false;}
        if(!busy.add(p.getUniqueId())){msg(p,"§eДождитесь завершения операции.");return false;}return true;}
    private void finish(UUID id){busy.remove(id);}
    private void fail(UUID id,String context,Throwable error){
        finish(id);getLogger().error("Auction "+context+"; verify durable state before compensation",error);
        msg(player(id),"§cОперация требует проверки. Не повторяйте её сразу.");
    }
    private String result(Result r){
        return switch(r){
            case OK->"§aГотово.";
            case NOT_OWNER->"§cЭто не ваш лот.";
            case NOT_FOUND->"§cЛот не найден.";
            case OWN_ITEM->"§cНельзя купить свой лот.";
            case NOT_AVAILABLE,STALE->"§eЛот уже куплен, возвращён, истёк или обрабатывается.";
            case BALANCE->"§cНедостаточно монет. Ничего не списано.";
            case SELLER_BALANCE->"§cУ продавца недостаточно средств для возврата.";
            case LIMIT->"§cДостигнут лимит лотов, почты или цены. Проверьте /ah mail.";
            case PROFILE->"§cПрофиль или баланс недоступен.";
        };
    }
    private int number(String value){try{return Integer.parseInt(value);}catch(NumberFormatException e){return -1;}}
    private long positive(String value){try{long n=Long.parseLong(value);return n>0?n:-1;}catch(NumberFormatException e){return -1;}}
    private int index(String value){return Math.clamp(number(value)-1,0,999);}
    private void help(Player p){msg(p,"§f/ah — рынок • /ah sell <цена> — выставить стопку");
        msg(p,"§f/ah mine — мои лоты • /ah mail — почта предметов");
        msg(p,"§f/ah list [market|mine|mail] [страница] — текстовый список");
        msg(p,"§f/ah info <ID> • /ah buy <ID> • /ah cancel <ID> • /ah claim <ID>");
    }
    @Override public boolean onCommand(CommandSender sender,Command cmd,String label,String[] a){
        if(cmd.getName().equals("ahadmin"))return admin(sender,a);
        if(!(sender instanceof Player p)){sender.sendMessage("Только игрок.");return true;}
        if(a.length==0){show(p,View.MARKET,0,false);return true;}
        String mode=a[0].toLowerCase(Locale.ROOT);
        switch(mode){
            case "help"->help(p);
            case "mine","mail"->show(p,mode.equals("mine")?View.MINE:View.MAIL,a.length>1?index(a[1]):0,false);
            case "list"->{
                View v=View.MARKET;int i=1;if(a.length>1&&Set.of("market","mine","mail").contains(a[1].toLowerCase(Locale.ROOT))){
                    v=View.valueOf(a[1].toUpperCase(Locale.ROOT));i++;
                }show(p,v,a.length>i?index(a[i]):0,true);
            }
            case "sell"->{
                if(a.length<2||a.length>3||(a.length==3&&!a[2].equalsIgnoreCase("confirm"))){msg(p,"§e/ah sell <цена> [confirm]");break;}
                long price=positive(a[1]);if(price<1||price>limits.maxPrice()){msg(p,"§cЦена от 1 до "+limits.maxPrice()+" монет.");break;}
                if(!allowed(p)){msg(p,"§cНедоступно в бою или вне выживания.");break;}
                try{
                    int slot=p.getInventory().getHeldItemIndex();Item item=p.getInventory().getItem(slot).clone();byte[] raw=AuctionItems.encode(item);
                    if(a.length==3)sell(p,slot,item,raw,price);else confirmSell(p,slot,item,raw,price);
                }catch(IOException|RuntimeException e){msg(p,"§cПредмет не поддерживается аукционом.");}
            }
            case "info","buy","cancel","claim"->{
                long id=a.length==2?positive(a[1]):-1;if(id<1){msg(p,"§e/ah "+mode+" <ID>");break;}
                switch(mode){case "info"->info(p,id);case "buy"->buy(p,id);case "cancel"->cancel(p,id);default->claim(p,id);}
            }
            default -> {int page=positive(mode)>0?index(mode):-1;if(page>=0)show(p,View.MARKET,page,false);else help(p);}
        }return true;
    }
    private boolean browse(Player p){
        if(!allowed(p)){msg(p,"§cАукцион недоступен в бою или вне выживания.");return false;}
        long now=System.currentTimeMillis();if(lastBrowse.getOrDefault(p.getUniqueId(),0L)+300>now){msg(p,"§7Подождите немного.");return false;}
        lastBrowse.put(p.getUniqueId(),now);return true;
    }
    private String remaining(Lot l){long minutes=Math.max(0,(l.expires()-repo.now()+59)/60);return minutes>=60?(minutes/60)+" ч "+(minutes%60)+" мин":minutes+" мин";}
    private void show(Player p,View view,int page,boolean text){
        if(!browse(p))return;UUID id=p.getUniqueId();
        repo.page(view,id,page).whenComplete((rows,error)->main(()->{
            Player q=player(id);if(q!=p||!allowed(q))return;if(error!=null){getLogger().error("Auction page failed",error);msg(q,"§cАукцион недоступен.");return;}
            if(text){
                msg(q,"§d"+name(view)+" • Страница "+(rows.index()+1));
                for(Lot l:rows.lots())msg(q,"§f#"+l.id()+" "+l.title()+" ×"+l.count()+" §6"+l.price()+" монет §7("+l.sellerName()+")");
                if(rows.lots().isEmpty())msg(q,"§7Пока пусто.");
                if(rows.next())msg(q,"§7Следующая: /ah list "+view.name().toLowerCase(Locale.ROOT)+" "+(rows.index()+2));
                return;
            }
            List<ChestUI.Button> b=new ArrayList<>();
            for(int i=0;i<rows.lots().size();i++){
                Lot l=rows.lots().get(i);String action=view==View.MAIL?"Забрать предмет":view==View.MINE?"Снять с продажи":"Подробнее / купить";
                b.add(new ChestUI.Button(slots[i],l.icon(),"§f"+l.title()+" §7×"+l.count(),r->confirm(r,view,l),
                    "§7Лот #"+l.id()+" • "+l.sellerName(),"§6"+l.price()+" монет",view==View.MAIL?"§aВ почте":"§7До возврата "+remaining(l),"§b"+action));
            }
            if(rows.lots().isEmpty())b.add(new ChestUI.Button(22,339,"§7Здесь пока пусто",null));
            b.add(new ChestUI.Button(0,54,"§eРынок",r->show(r,View.MARKET,0,false)));
            b.add(new ChestUI.Button(4,388,"§aМои лоты",r->show(r,View.MINE,0,false)));
            b.add(new ChestUI.Button(8,130,"§dПочта предметов",r->show(r,View.MAIL,0,false)));
            b.add(new ChestUI.Button(45,262,"§7Назад",r->show(r,view,Math.max(0,rows.index()-1),false),"§7Предыдущая страница"));
            b.add(new ChestUI.Button(46,340,"§eПродажа",null,"§7Держите стопку в руке","§f/ah sell <цена>","§7Комиссия "+limits.tax()+"%, возврат через "+limits.hours()+" ч."));
            b.add(new ChestUI.Button(49,399,"§7Страница "+(rows.index()+1),r->getServer().dispatchCommand(r,"menu")));
            if(rows.next())b.add(new ChestUI.Button(52,262,"§aСледующая",r->show(r,view,rows.index()+1,false)));
            ui.open(q,"§5✦ NEXORA • "+name(view),b);
        }));
    }
    private String name(View v){return switch(v){case MARKET->"АУКЦИОН";case MINE->"МОИ ЛОТЫ";case MAIL->"ПОЧТА";default->"АУКЦИОН";};}
    private void info(Player p,long id){
        if(!browse(p))return;UUID u=p.getUniqueId();
        repo.read(id).whenComplete((o,e)->main(()->{
            Player q=player(u);if(q!=p)return;
            if(e!=null){msg(q,"§cОшибка чтения.");return;}
            Lot l=o.lot();if(l==null||l.status()!=Status.ACTIVE&&!l.holder().equals(u)){msg(q,"§7Лот недоступен.");return;}
            msg(q,"§f#"+l.id()+" "+l.title()+" ×"+l.count()+" §6"+l.price()+" монет §7• "+l.sellerName());
            try{for(String detail:AuctionItems.details(AuctionItems.decode(l.item())))msg(q,detail);}
            catch(IOException|RuntimeException ex){msg(q,"§cДанные предмета недоступны; не покупайте этот лот.");}
        }));
    }
    private void confirm(Player p,View v,Lot l){
        if(!allowed(p))return;
        if(v==View.MARKET&&l.seller().equals(p.getUniqueId()))v=View.MINE;
        View selected=v;
        String action=v==View.MAIL?"Забрать предмет":v==View.MINE?"Снять с продажи":"Купить";
        List<String> details=new ArrayList<>();
        details.add("§6"+l.price()+" монет");details.add("§7Продавец: "+l.sellerName());
        try{details.addAll(AuctionItems.details(AuctionItems.decode(l.item())));}
        catch(IOException|RuntimeException e){msg(p,"§cДанные лота повреждены, обратитесь к администратору.");return;}
        ui.open(p,"§5✦ NEXORA • ЛОТ #"+l.id(),List.of(
            new ChestUI.Button(13,l.icon(),"§f"+l.title()+" ×"+l.count(),details,null),
            new ChestUI.Button(21,133,"§a"+action,q->{switch(selected){case MAIL->claim(q,l.id());case MINE->cancel(q,l.id());default->buy(q,l.id());}},
                selected==View.MARKET?"§7Списание "+l.price()+" монет, предмет в /ah mail":"§7Предмет сохраняется в почте до выдачи"),
            new ChestUI.Button(23,152,"§cОтмена",q->show(q,selected,0,false))));
    }
    private void confirmSell(Player p,int slot,Item item,byte[] raw,long price){
        String title=AuctionItems.safeText(item.getDisplayName(),100);
        List<String> details=new ArrayList<>();
        details.add("§6Цена всей стопки: "+price);details.add("§7Комиссия: "+repo.fee(price)+" монет");details.add("§7Вы получите: "+(price-repo.fee(price)));
        details.addAll(AuctionItems.details(item));
        ui.open(p,"§5✦ NEXORA • ВЫСТАВИТЬ ЛОТ",List.of(
            new ChestUI.Button(13,AuctionItems.icon(item),"§f"+title+" ×"+item.getCount(),details,null),
            new ChestUI.Button(21,133,"§aВыставить",q->sell(q,slot,item,raw,price),"§7Стопка из руки уйдёт на аукцион."),
            new ChestUI.Button(23,152,"§cОтмена",q->show(q,View.MARKET,0,false))));
    }
    private boolean sameHand(Player p,int slot,Item item){return allowed(p)&&p.getInventory().getHeldItemIndex()==slot&&p.getInventory().getItem(slot).equalsExact(item);}
    private void sell(Player p,int slot,Item item,byte[] raw,long price){
        if(!sameHand(p,slot,item)){msg(p,"§cПредмет в руке изменился. Начните заново.");return;}
        if(!start(p))return;UUID id=p.getUniqueId();
        String title=AuctionItems.safeText(item.getDisplayName(),110);
        track(repo.prepare(id,AuctionItems.safeText(p.getName(),60),title,AuctionItems.icon(item),item.getCount(),raw,price),(o,error)->{
            if(error!=null){fail(id,"prepare sale",error);return;}
            if(o.result()!=Result.OK){finish(id);msg(player(id),result(o.result()));return;}
            Lot l=o.lot();Player q=player(id);
            if(q!=p||!sameHand(q,slot,item)||!getServer().shouldSavePlayerData()){
                track(repo.abort(l.id(),id),(a,e)->{if(e!=null||a.result()!=Result.OK){fail(id,"abort #"+l.id(),e==null?new IllegalStateException(a.result().name()):e);return;}finish(id);msg(player(id),"§eПредмет изменился или игрок вышел. Продажа отменена.");});
                return;
            }
            try{
                if(!q.getInventory().setItem(slot,Item.get(0))||!q.getInventory().getItem(slot).isNull()
                        ||!AuctionItems.saveVerified(q,l.marker(),slot,Item.get(0))){
                    fail(id,"sale escrow #"+l.id(),new IllegalStateException("Inventory write/save not verified"));return;
                }
                track(repo.activate(l.id(),id),(a,e)->{
                    if(e!=null||a.result()!=Result.OK){fail(id,"activate #"+l.id(),e==null?new IllegalStateException(a.result().name()):e);return;}
                    finish(id);msg(player(id),"§aВыставлен лот #"+l.id()+" за "+price+" монет.");
                });
            }catch(RuntimeException e){fail(id,"sale #"+l.id(),e);}
        });
    }
    private void buy(Player p,long id){
        if(!start(p))return;UUID who=p.getUniqueId();
        track(repo.buy(id,who),(o,e)->{
            if(e!=null){fail(who,"purchase #"+id,e);return;}finish(who);Player q=player(who);
            if(o.result()!=Result.OK){msg(q,result(o.result()));return;}
            Lot l=o.lot();if(q!=null)core.refreshPlayerHud(q);Player seller=player(l.seller());
            if(seller!=null){core.refreshPlayerHud(seller);msg(seller,"§aЛот #"+id+" продан! +"+l.proceeds()+" монет.");}
            msg(q,"§aКуплен лот #"+id+". Предмет ожидает в /ah mail (даже после выхода).");
        });
    }
    private void cancel(Player p,long id){
        if(!start(p))return;UUID who=p.getUniqueId();
        track(repo.cancel(id,who),(o,e)->{if(e!=null){fail(who,"cancel #"+id,e);return;}finish(who);
            msg(player(who),o.result()==Result.OK?"§aЛот снят, предмет в /ah mail.":result(o.result()));});
    }
    private int free(Player p){for(int i=0;i<36;i++)if(p.getInventory().getItem(i).isNull())return i;return -1;}
    private void claim(Player p,long id){
        if(!allowed(p)||free(p)<0){msg(p,"§eОсвободите одну ячейку инвентаря и выйдите из боя.");return;}
        if(!start(p))return;UUID who=p.getUniqueId();
        track(repo.beginClaim(id,who),(o,error)->{
            if(error!=null){fail(who,"claim #"+id,error);return;}
            if(o.result()!=Result.OK){finish(who);msg(player(who),result(o.result()));return;}
            Lot l=o.lot();Player q=player(who);int slot=q==p&&allowed(q)?free(q):-1;
            if(slot<0||!getServer().shouldSavePlayerData()){
                track(repo.releaseClaim(id,who,l.marker()),(a,e)->{if(e!=null||a.result()!=Result.OK){fail(who,"release #"+id,e==null?new IllegalStateException(a.result().name()):e);return;}
                    finish(who);msg(player(who),"§eНет места или игрок вышел. Предмет остался в почте.");});return;
            }
            try{
                Item item=AuctionItems.decode(l.item());
                if(item.getCount()!=l.count()||!q.getInventory().setItem(slot,item)
                        ||!q.getInventory().getItem(slot).equalsExact(item)||!AuctionItems.saveVerified(q,l.marker(),slot,item)){
                    fail(who,"delivery #"+id,new IllegalStateException("Inventory delivery not verified"));return;
                }
                track(repo.finishClaim(id,who,l.marker()),(a,e)->{
                    if(e!=null||a.result()!=Result.OK){fail(who,"finish delivery #"+id,e==null?new IllegalStateException(a.result().name()):e);return;}
                    finish(who);msg(player(who),"§aПредмет из лота #"+id+" получен.");
                });
            }catch(IOException|RuntimeException e){fail(who,"delivery #"+id,e);}
        });
    }
    private boolean admin(CommandSender sender,String[] a){
        if(!sender.hasPermission("nexora.auction.admin"))return true;
        if(a.length>=1&&a[0].equalsIgnoreCase("review")){
            int page=a.length>1?index(a[1]):0;
            repo.page(View.REVIEW,null,page).whenComplete((v,e)->main(()->{
                if(e!=null){sender.sendMessage("§cЖурнал не прочитан.");return;}
                sender.sendMessage("§eСпорные или выполняющиеся операции, стр. "+(v.index()+1)+": "+v.lots().size());
                for(Lot l:v.lots())sender.sendMessage("#"+l.id()+" "+l.status()+" "+l.title()+" x"+l.count()+" holder="+l.holder()+" marker="+l.marker());
                if(v.next())sender.sendMessage("§e/ahadmin review "+(v.index()+2));
            }));return true;
        }
        if(a.length==3&&a[0].equalsIgnoreCase("refund")&&a[2].equals("CONFIRM")&&positive(a[1])>0){
            long id=positive(a[1]);
            track(repo.refund(id),(o,e)->{
                if(e!=null){getLogger().error("Refund #"+id,e);sender.sendMessage("§cОшибка возврата, проверьте журнал.");return;}
                if(o.result()!=Result.OK){sender.sendMessage(result(o.result()));return;}
                Lot l=o.lot();sender.sendMessage("§aВозврат лота #"+id+": покупателю "+l.price()+" монет, предмет продавцу.");
                Player buyer=player(l.buyer()),seller=player(l.seller());
                if(buyer!=null){core.refreshPlayerHud(buyer);msg(buyer,"§aЛот #"+id+" возвращён, +"+l.price()+" монет.");}
                if(seller!=null){core.refreshPlayerHud(seller);msg(seller,"§eЛот #"+id+" возвращён, предмет в почте.");}
                getLogger().info("Auction refund #"+id+" approved by "+sender.getName());
            });return true;
        }
        sender.sendMessage("§e/ahadmin review [страница] | /ahadmin refund <ID> CONFIRM (только невыданные предметы).");return true;
    }
}
