package ru.nexora.gameplay.trade;

import cn.nukkit.Player;
import cn.nukkit.command.*;
import cn.nukkit.event.*;
import cn.nukkit.event.player.*;
import ru.nexora.gameplay.ui.ChestUI;
import cn.nukkit.item.Item;
import cn.nukkit.plugin.PluginBase;
import ru.nexora.nukkit.NexoraPlugin;
import ru.nexora.gameplay.pvp.PvpPlugin;
import java.nio.file.*;
import java.util.*;
import java.io.*;

public final class TradePlugin extends PluginBase implements Listener {
    private NexoraPlugin core;private PvpPlugin pvp;private volatile boolean active;
    private record Product(String key,int id,String name,int buy,int sell){}
    private ChestUI ui;
    private final Map<String,Product> products=new LinkedHashMap<>();
    // Fallback additions for upgraded installations. Existing configured prices always win.
    private static final List<Product> EXPANDED=List.of(
        new Product("stone",1,"Камень",4,1),new Product("sand",12,"Песок",4,1),
        new Product("gravel",13,"Гравий",4,1),new Product("glass",20,"Стекло",7,2),
        new Product("obsidian",49,"Обсидиан",55,18),new Product("coal",263,"Уголь",16,5),
        new Product("redstone",331,"Редстоун",10,3),new Product("emerald",388,"Изумруд",90,30),
        new Product("quartz",406,"Кварц",14,4),new Product("string",287,"Нить",8,2),
        new Product("bone",352,"Кость",8,2),new Product("gunpowder",289,"Порох",18,6),
        new Product("leather",334,"Кожа",18,5),new Product("sugarcane",338,"Тростник",6,1),
        new Product("paper",339,"Бумага",8,2),new Product("arrow",262,"Стрела",7,1),
        new Product("steak",364,"Стейк",20,5),new Product("melon",360,"Ломтик арбуза",4,1),
        new Product("pumpkin",86,"Тыква",14,4),new Product("snow",332,"Снежок",3,1),
        new Product("clay",337,"Глина",9,2),new Product("slimeball",341,"Сгусток слизи",22,7)
    );
    
    private final Set<UUID> busy=new HashSet<>();
    private final Properties pending=new Properties();private Path journal;
    @Override public void onEnable(){
        core=(NexoraPlugin)getServer().getPluginManager().getPlugin("NEXORA");pvp=(PvpPlugin)getServer().getPluginManager().getPlugin("NEXORA_PvP");
        ui=(ChestUI)getServer().getPluginManager().getPlugin("NEXORA_UI");saveDefaultConfig();journal=getDataFolder().toPath().resolve("pending-trades.properties");
        try{if(Files.exists(journal))try(Reader r=Files.newBufferedReader(journal)){pending.load(r);}}catch(IOException e){getLogger().error("Trade journal unreadable",e);getServer().getPluginManager().disablePlugin(this);return;}
        for(String key:getConfig().getSection("items").getKeys(false)){
            String path="items."+key+".";
            int id=getConfig().getInt(path+"id"),buy=getConfig().getInt(path+"buy"),sell=getConfig().getInt(path+"sell");
            if(id>0&&sell>0&&buy>sell&&buy<=100000&&Item.get(id).getId()==id)
                products.put(key,new Product(key,id,getConfig().getString(path+"name",key),buy,sell));
        }
        if(getConfig().getBoolean("expanded-catalog",true))for(Product product:EXPANDED)
            if(!getConfig().getSection("items").getKeys(false).contains(product.key())&&Item.get(product.id()).getId()==product.id()&&!Item.get(product.id()).isNull())
                products.putIfAbsent(product.key(),product);
        getConfig().getStringList("disabled-products").forEach(products::remove);
        active=true;getServer().getPluginManager().registerEvents(this,this);
        getLogger().info("NEXORA Trade ready: "+products.size()+" products; pending review: "+pending.size());
    }
    private boolean journal(String key,String value){
        String previous=(String)pending.get(key);
        if(value==null)pending.remove(key);else pending.setProperty(key,value);
        Path temp=journal.resolveSibling("pending.tmp");
        try{
            try(Writer w=Files.newBufferedWriter(temp)){pending.store(w,"Unresolved trades; verify inventory and NEXORA ledger before manual compensation.");}
            try{Files.move(temp,journal,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);}catch(AtomicMoveNotSupportedException e){Files.move(temp,journal,StandardCopyOption.REPLACE_EXISTING);}
            return true;
        }catch(IOException e){if(previous==null)pending.remove(key);else pending.setProperty(key,previous);getLogger().error("Cannot persist trade journal",e);return false;}
    }
    @Override public boolean onCommand(CommandSender s,Command c,String label,String[] a){
        if(c.getName().equals("tradeadmin")){
            if(!s.hasPermission("nexora.trade.admin"))return true;
            s.sendMessage("§eНезавершённых операций: "+pending.size());for(String key:pending.stringPropertyNames())s.sendMessage(key+" "+pending.getProperty(key));return true;
        }
        if(!(s instanceof Player p)){s.sendMessage("Только игрок.");return true;}
        boolean buy=c.getName().equals("shop");
        if(a.length==0){show(p,buy);return true;}
        if(a.length!=2||!products.containsKey(a[0].toLowerCase(Locale.ROOT))){p.sendMessage("§e/"+c.getName()+" <товар> <1–64>. Товары: "+products.keySet());return true;}
        try{trade(p,buy,products.get(a[0].toLowerCase(Locale.ROOT)),Integer.parseInt(a[1]));}
        catch(NumberFormatException e){p.sendMessage("§cВведите количество от 1 до 64.");}return true;
    }
    private void show(Player p,boolean buy){show(p,buy,0);}
    private void show(Player p,boolean buy,int requestedPage){
        List<Product> all=new ArrayList<>(products.values());
        int maxPage=Math.max(0,(all.size()-1)/28),page=Math.clamp(requestedPage,0,maxPage);
        List<ChestUI.Button> buttons=new ArrayList<>();
        buttons.add(new ChestUI.Button(4,339,"§dСтраница "+(page+1)+"/"+(maxPage+1),null,"§7Товаров: "+all.size()));
        for(int i=page*28;i<Math.min(all.size(),(page+1)*28);i++){
            int index=i-page*28,slot=10+(index/7)*9+(index%7);Product a=all.get(i);
            buttons.add(new ChestUI.Button(slot,a.id(),"§f"+a.name(),q->quantity(q,buy,a,page),"§6"+(buy?a.buy():a.sell())+" монет за шт.", "§7Выбрать количество"));
        }
        if(page>0)buttons.add(new ChestUI.Button(47,262,"§7Предыдущая",q->show(q,buy,page-1)));
        if(page<maxPage)buttons.add(new ChestUI.Button(51,262,"§aСледующая",q->show(q,buy,page+1)));
        buttons.add(new ChestUI.Button(45,262,"§7Назад",q->getServer().dispatchCommand(q,"menu")));
        ui.open(p,buy?"§5✦ NEXORA • МАГАЗИН":"§6✦ NEXORA • СКУПЩИК",buttons);
    }
    private void quantity(Player p,boolean buy,Product product,int page){
        List<ChestUI.Button> buttons=new ArrayList<>();
        buttons.add(new ChestUI.Button(13,product.id(),"§d"+product.name(),null,buy?"§7Покупка":"§7Продажа"));
        int[] counts={1,16,32,64};
        for(int i=0;i<counts.length;i++){int count=counts[i];
            buttons.add(new ChestUI.Button(20+i,product.id(),"§f×"+count,q->trade(q,buy,product,count),"§6"+((long)count*(buy?product.buy():product.sell()))+" монет",buy?"§7Нажмите, чтобы купить":"§7Нажмите, чтобы продать"));
        }
        buttons.add(new ChestUI.Button(45,262,"§7К товарам",q->show(q,buy,page)));
        ui.open(p,buy?"ПОКУПКА":"ПРОДАЖА",buttons);
    }
    private boolean allowed(Player p){return p!=null&&p.isOnline()&&p.isSurvival()&&!pvp.inCombat(p)&&!Set.of("nexora_dungeon","nexora_event_arena").contains(p.getLevel().getFolderName());}
    private int count(Player p,Product product){
        int n=0;for(int slot=0;slot<36;slot++){Item i=p.getInventory().getItem(slot);if(i.getId()==product.id()&&i.getDamage()==0&&!i.hasCompoundTag())n+=i.getCount();}return n;
    }
    private void trade(Player p,boolean buy,Product product,int qty){
        UUID player=p.getUniqueId();
        if(!allowed(p)||qty<1||qty>64||!busy.add(player)){p.sendMessage("§cТорговля недоступна или операция уже выполняется.");return;}
        long amount=(long)qty*(buy?product.buy():product.sell());Item item=Item.get(product.id(),0,qty);
        if(buy?!p.getInventory().canAddItem(item):count(p,product)<qty){busy.remove(player);p.sendMessage("§eНедостаточно места или ресурсов.");return;}
        String order=UUID.randomUUID().toString(),meta=player+" "+(buy?"BUY":"SELL")+" "+product.key()+" "+qty+" "+amount;
        if(!journal(order,"PREPARED "+meta)){busy.remove(player);p.sendMessage("§cОшибка журнала, торговля отменена.");return;}
        if(buy){
            core.adjustGameplayBalance(player,-amount,"SHOP_BUY:"+order).whenComplete((ok,error)->main(()->{
                Player current=getServer().getPlayer(player).orElse(null);
                if(error!=null){
                    Throwable cause=error;while(cause.getCause()!=null)cause=cause.getCause();
                    if(cause instanceof IllegalStateException&&"Insufficient funds or profile unavailable".equals(cause.getMessage()))journal(order,null);
                    else getLogger().warning("Pending purchase "+order+" needs ledger review: "+error);
                    busy.remove(player);if(current!=null)current.sendMessage("§cПокупка не выполнена, проверьте баланс.");return;
                }
                if(!allowed(current)||!current.getInventory().canAddItem(item)){
                    core.adjustGameplayBalance(player,amount,"SHOP_REFUND:"+order).whenComplete((r,x)->main(()->finish(player,order,x,"§eПокупка отменена, деньги возвращены.")));return;
                }
                if(!journal(order,"DEBITED_DELIVERY_UNCERTAIN "+meta)){busy.remove(player);current.sendMessage("§cПокупка требует проверки администратором: "+order);return;}
                try{
                    Item[] leftovers=current.getInventory().addItem(item);current.save(false);
                    if(leftovers.length>0){busy.remove(player);current.sendMessage("§eЧастичная выдача, обратитесь к администратору: "+order);return;}
                    finish(player,order,null,"§aКуплено: "+product.name()+" ×"+qty);
                }catch(RuntimeException e){busy.remove(player);getLogger().error("Purchase needs manual review "+order,e);}
            }));
        }else{
            // Exact unmodified item stacks only; durable journal BEFORE inventory changes.
            int remaining=qty;
            try{
                for(int slot=0;slot<36&&remaining>0;slot++){
                    Item i=p.getInventory().getItem(slot);
                    if(i.getId()!=product.id()||i.getDamage()!=0||i.hasCompoundTag())continue;
                    int take=Math.min(remaining,i.getCount());
                    Item newItem=i.clone();newItem.setCount(i.getCount()-take);
                    if(!p.getInventory().setItem(slot,newItem.getCount()==0?Item.get(0):newItem))throw new IllegalStateException("Inventory write rejected");
                    remaining-=take;
                }
                if(remaining!=0)throw new IllegalStateException("Inventory changed");
                p.save(false);
                if(!journal(order,"REMOVED_CREDIT_UNCERTAIN "+meta)){busy.remove(player);p.sendMessage("§cПродажа требует проверки: "+order);return;}
                core.adjustGameplayBalance(player,amount,"SHOP_SELL:"+order).whenComplete((ok,error)->main(()->finish(player,order,error,"§aПродано: "+product.name()+" ×"+qty+" +"+amount+" монет")));
            }catch(RuntimeException error){busy.remove(player);getLogger().error("Sale requires manual review "+order,error);p.sendMessage("§cПродажа требует проверки: "+order);}
        }
    }
    private void finish(UUID id,String order,Throwable error,String message){
        busy.remove(id);Player p=getServer().getPlayer(id).orElse(null);
        if(error!=null){getLogger().error("Trade requires manual review "+order,error);if(p!=null)p.sendMessage("§cОперация требует проверки: "+order);return;}
        if(!journal(order,null))getLogger().warning("Completed trade left in journal: "+order);
        if(p!=null)p.sendMessage(message);
    }
    private void main(Runnable r){if(active)try{getServer().getScheduler().scheduleTask(this,r);}catch(RuntimeException ignored){}}
    @Override public void onDisable(){active=false;}
}
