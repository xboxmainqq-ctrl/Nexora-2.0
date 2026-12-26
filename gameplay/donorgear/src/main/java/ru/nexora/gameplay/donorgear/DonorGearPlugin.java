package ru.nexora.gameplay.donorgear;

import cn.nukkit.Player;
import cn.nukkit.command.*;
import cn.nukkit.entity.Entity;
import cn.nukkit.entity.EntityLiving;
import cn.nukkit.event.*;
import cn.nukkit.event.entity.*;
import cn.nukkit.event.player.*;
import cn.nukkit.item.Item;
import cn.nukkit.level.Position;
import cn.nukkit.plugin.PluginBase;
import cn.nukkit.potion.Effect;
import cn.nukkit.potion.Potion;
import cn.nukkit.item.ItemID;
import ru.nexora.gameplay.pvp.PvpPlugin;
import ru.nexora.gameplay.ui.ChestUI;
import ru.nexora.nukkit.NexoraPlugin;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

public final class DonorGearPlugin extends PluginBase implements Listener {
    private NexoraPlugin core;private PvpPlugin pvp;private ChestUI ui;
    private GearRepository repo;private GearItems items;
    private volatile boolean active;
    private final Set<UUID> busy=new HashSet<>();
    private final Map<UUID,Long> requests=new HashMap<>();
    private record BuffSession(Player session,Map<Integer,Effect> buffs,boolean combatAllowed){}
    private record Candidate(GearItems.Identity identity,boolean equipped){}
    private final Map<UUID,BuffSession> activeBuffs=new HashMap<>();
    private record RunePlan(Player owner,EntityLiving affected,Entity hit,GearItems.Identity gear,int slot){}
    private record MobRune(EntityLiving entity,Effect effect,long expires){}
    private final Map<UUID,MobRune> mobRunes=new HashMap<>();
    private final Set<UUID> runePending=new HashSet<>();
    private final Map<UUID,Long> runeNext=new HashMap<>();
    private long serial;
    private static final Set<String> SPECIAL=Set.of("nexora_event_arena","nexora_dungeon");
    private static final int[] SLOTS={10,11,12,13,14,15,16,19,20,21,22,23,24,25,28,29,30,31,32,33,34};

    @Override public void onEnable(){
        core=(NexoraPlugin)getServer().getPluginManager().getPlugin("NEXORA");
        pvp=(PvpPlugin)getServer().getPluginManager().getPlugin("NEXORA_PvP");
        ui=(ChestUI)getServer().getPluginManager().getPlugin("NEXORA_UI");
        repo=new GearRepository(core.gameplayDatabase());
        try{
            repo.initialize().get(15,TimeUnit.SECONDS);
            Path key=getDataFolder().toPath().resolve("gear-signing.key");
            if(!Files.exists(key)&&repo.hasOrders().get(15,TimeUnit.SECONDS))throw new IllegalStateException("Existing orders but signing key missing; recover backup key");
            items=new GearItems(GearSigner.load(key));
            for(var p:GearCatalog.products()){
                items.create(p,UUID.randomUUID());
                if(p.category()==GearCatalog.Category.POTION&&Potion.getPotion(p.meta())==null)throw new IllegalStateException("Unsupported potion: "+p.sku());
                if(p.rune()!=null&&Effect.getEffect(p.rune().buff().id())==null)throw new IllegalStateException("Unsupported rune: "+p.sku());
            } // check actual engine item IDs and enchant caps before charging anyone
        }catch(Exception e){getLogger().error("Could not initialize donor equipment shop",e);getServer().getPluginManager().disablePlugin(this);return;}
        active=true;getServer().getPluginManager().registerEvents(this,this);
        getServer().getScheduler().scheduleRepeatingTask(this,this::tickBuffs,10);
        getLogger().info("NEXORA DonorGear ready: "+GearCatalog.products().size()+" fixed-price products; 18 combat runes; native enchant caps retained and bounded signed extensions");
    }
    private void main(Runnable r){if(active)try{getServer().getScheduler().scheduleTask(this,r);}catch(RuntimeException ignored){}}
    private Player player(UUID id){return getServer().getPlayer(id).orElse(null);}
    private static void msg(CommandSender p,String s){if(p!=null)p.sendMessage("§5§lNEXORA §r§8» §r"+s);}
    private boolean special(Position pos){return pos==null||pos.getLevel()==null||SPECIAL.contains(pos.getLevel().getFolderName());}
    private boolean protectedArea(Position pos){return special(pos)||pvp.protectedLocation(pos);}
    private boolean canBrowse(Player p){return active&&p!=null&&p.isOnline()&&p.isAlive()&&!pvp.inCombat(p)&&!special(p);}
    private boolean canShop(Player p){return canBrowse(p)&&p.isSurvival();}
    private boolean canActivate(Player p){return canShop(p)&&!protectedArea(p);}
    private boolean canConsume(Player p){return active&&p!=null&&p.isOnline()&&p.isAlive()&&p.isSurvival()&&!protectedArea(p);}
    private boolean canBonus(Player p){return active&&p!=null&&p.isOnline()&&p.isAlive()&&p.isSurvival()&&!protectedArea(p);}
    private int free(Player p){for(int i=0;i<36;i++)if(p.getInventory().getItem(i).isNull())return i;return -1;}
    private String translate(GearRepository.Result r){return switch(r){
        case BALANCE->"§cНедостаточно NXCoins либо превышен лимит кошелька.";
        case LIMIT->"§cПочта заполнена. Получите или верните невыданные заказы.";
        case PROFILE->"§cПрофиль ещё не загружен.";
        case OWNER->"§cЭтот заказ вам не принадлежит.";
        case NOT_FOUND->"§cПредмет или заказ не найден.";
        case STALE->"§eЗаказ уже получен, возвращён, проверяется или состояние изменилось.";
        case WAIT->"§eДождитесь перезарядки.";
        default->"§cОперация недоступна.";
    };}
    private boolean start(Player p){
        if(!canShop(p)){msg(p,p!=null&&!p.isSurvival()?"§eПерейдите в режим выживания для покупки, выдачи или активации.":"§eМагазин недоступен в бою, данже или на арене.");return false;}
        if(!busy.add(p.getUniqueId())){msg(p,"§eДождитесь предыдущей операции.");return false;}
        return true;
    }
    private void finish(UUID id){busy.remove(id);}
    private void fail(UUID id,String stage,Throwable e){
        busy.remove(id);getLogger().error("DonorGear "+stage+" player="+id,e);
        msg(player(id),"§cОперация требует проверки. Не повторяйте спорную выдачу; посмотрите /donorgear mail.");
    }
    private void balance(Player p,Consumer<Long> use){
        if(!canBrowse(p)){msg(p,"§eМагазин недоступен в бою, данже или на арене.");return;}
        UUID id=p.getUniqueId();long ticket=++serial;requests.put(id,ticket);
        repo.coins(id).whenComplete((coins,error)->main(()->{
            if(player(id)!=p||!canBrowse(p)||!Objects.equals(requests.get(id),ticket))return;
            if(error!=null){getLogger().error("Could not load gear wallet",error);msg(p,"§cКошелёк недоступен.");return;}
            use.accept(coins);
        }));
    }
    private ChestUI.Button card(int slot,GearCatalog.Product p,long coins,Consumer<Player> click){
        ArrayList<String> lore=new ArrayList<>(items.lore(p));
        lore.add("§6Цена: "+p.cost()+" NXCoins");
        lore.add(coins>=p.cost()?"§aНажми для покупки":"§cНедостаточно NXCoins");
        return new ChestUI.Button(slot,items.preview(p),p.name(),click,lore.toArray(String[]::new));
    }
    private void menu(Player p){
        balance(p,coins->{
            List<ChestUI.Button> b=new ArrayList<>();
            b.add(new ChestUI.Button(4,388,"§6§lNXCoins: "+coins,null,"§7Вторая игровая валюта","§7Фиксированные цены, без случайных призов"));
            int[] slots={10,12,14,16,22};int i=0;
            for(var cat:GearCatalog.Category.values())b.add(new ChestUI.Button(slots[i++],cat.icon,"§d"+cat.title,q->category(q,cat),"§7Предметов: "+GearCatalog.products(cat).size()));
            b.add(new ChestUI.Button(30,54,"§eПочта заказов",q->mail(q,0,false),"§7Выдача и возврат невыданного товара"));
            b.add(new ChestUI.Button(32,399,"§bАктивировать голову / талисман",this::activate,"§7Талисман в руке или голова в руке/на голове","§7Только вне боя и защищённых зон"));
            b.add(new ChestUI.Button(40,340,"§dРуны экипировки",this::inspect,"§7Показывает новые эффекты имеющихся предметов.","§7Работает и со старыми подписанными вещами."));
            b.add(new ChestUI.Button(45,262,"§7К донату",q->getServer().dispatchCommand(q,"donate")));
            ui.open(p,"§5✦ NEXORA • ОРУЖЕЙНАЯ",b);
        });
    }
    private void category(Player p,GearCatalog.Category cat){
        balance(p,coins->{
            List<ChestUI.Button> b=new ArrayList<>();
            b.add(new ChestUI.Button(4,388,"§6NXCoins: "+coins,null,"§7Все предметы — за игровую валюту"));
            List<GearCatalog.Product> goods=GearCatalog.products(cat);
            for(int i=0;i<goods.size();i++){var product=goods.get(i);b.add(card(SLOTS[i],product,coins,q->confirm(q,product)));}
            b.add(new ChestUI.Button(45,262,"§7К категориям",this::menu));
            ui.open(p,"§5✦ NEXORA • "+cat.title.toUpperCase(Locale.ROOT),b);
        });
    }
    private void confirm(Player p,GearCatalog.Product product){
        balance(p,coins->{
            List<ChestUI.Button> b=new ArrayList<>();b.add(card(13,product,coins,null));
            b.add(new ChestUI.Button(21,133,"§aКупить за "+product.cost()+" NXCoins",coins>=product.cost()?q->buy(q,product):null,"§7Вы получите ровно этот предмет","§7Требуется свободная ячейка"));
            b.add(new ChestUI.Button(23,152,"§cОтмена",q->category(q,product.category())));
            ui.open(p,"§5✦ ПОДТВЕРЖДЕНИЕ ПОКУПКИ",b);
        });
    }
    private void buy(Player p,GearCatalog.Product product){
        if(!start(p))return;UUID id=p.getUniqueId();
        if(free(p)<0||!getServer().shouldSavePlayerData()){finish(id);msg(p,"§eОсвободите отдельную ячейку инвентаря. Сохранение игрока должно быть включено.");return;}
        UUID order=UUID.randomUUID();
        repo.buy(id,product.sku(),order).whenComplete((out,e)->main(()->{
            if(e!=null){fail(id,"buy "+order,e);return;}
            if(out.result()!=GearRepository.Result.OK){finish(id);msg(player(id),translate(out.result()));return;}
            Player q=player(id);
            if(q!=null)core.refreshGameplayProfile(q);
            if(out.order().state()!=GearRepository.State.READY){finish(id);msg(q,translate(GearRepository.Result.STALE));return;}
            msg(q,"§aОплачено "+product.cost()+" NXCoins. Заказ "+order+" в почте.");
            if(q!=p||!canShop(p)||free(p)<0||!getServer().shouldSavePlayerData()){finish(id);msg(q,"§7Получите позднее через /donorgear mail.");return;}
            claimReserved(p,id,order);
        }));
    }
    private void claim(Player p,UUID order){
        if(!start(p))return;UUID id=p.getUniqueId();
        if(free(p)<0||!getServer().shouldSavePlayerData()){finish(id);msg(p,"§eНужна свободная ячейка и включённое сохранение.");return;}
        claimReserved(p,id,order);
    }
    private void claimReserved(Player p,UUID id,UUID order){
        repo.beginClaim(id,order).whenComplete((out,e)->main(()->{
            if(e!=null){fail(id,"reserve "+order,e);return;}
            if(out.result()!=GearRepository.Result.OK){finish(id);msg(player(id),translate(out.result()));return;}
            GearRepository.Order row=out.order();Player q=player(id);
            int slot=q==p&&canShop(p)?free(p):-1;GearCatalog.Product product=GearCatalog.product(row.sku());
            if(slot<0||!getServer().shouldSavePlayerData()||product==null){
                release(id,row,"§eИгрок вышел, нет места или товар временно недоступен. Заказ остался в почте.");return;
            }
            Item item;
            try{item=items.create(product,row.id());}catch(RuntimeException ex){getLogger().error("Gear build failed for "+row.id(),ex);release(id,row,"§cПредмет не создан. Заказ остался в почте.");return;}
            // From this point never release/refund automatically: Nukkit inventory or disk may already have changed.
            try{
                if(!q.getInventory().getItem(slot).isNull()||!q.getInventory().setItem(slot,item)
                        ||!q.getInventory().getItem(slot).equalsExact(item)||!items.saveVerified(q,row.marker(),slot,item)){
                    fail(id,"uncertain delivery "+order,new IllegalStateException("Inventory write/save not verified"));return;
                }
                repo.complete(id,row.id(),row.marker()).whenComplete((done,error)->main(()->{
                    if(error!=null||done.result()!=GearRepository.Result.OK){fail(id,"complete "+order,error==null?new IllegalStateException(done.result().name()):error);return;}
                    finish(id);msg(player(id),"§aПолучено: "+product.name()+"§r§a. Заказ закрыт.");
                }));
            }catch(RuntimeException ex){fail(id,"uncertain delivery "+order,ex);}
        }));
    }
    private void release(UUID id,GearRepository.Order row,String message){
        repo.release(id,row.id(),row.marker()).whenComplete((out,e)->main(()->{
            if(e!=null||out.result()!=GearRepository.Result.OK){fail(id,"release "+row.id(),e==null?new IllegalStateException(out.result().name()):e);return;}
            finish(id);msg(player(id),message);
        }));
    }
    private void refund(Player p,UUID order){
        if(!start(p))return;UUID id=p.getUniqueId();
        repo.refund(id,order).whenComplete((out,e)->main(()->{
            if(e!=null){fail(id,"refund "+order,e);return;}finish(id);
            Player q=player(id);if(out.result()!=GearRepository.Result.OK){msg(q,translate(out.result()));return;}
            if(q!=null)core.refreshGameplayProfile(q);msg(q,"§aНевыданный заказ возвращён: +"+out.order().cost()+" NXCoins.");
        }));
    }
    private void mail(Player p,int page,boolean textOnly){
        if(!canBrowse(p)){msg(p,"§eПочта недоступна в бою, данже или на арене.");return;}
        UUID id=p.getUniqueId();long ticket=++serial;requests.put(id,ticket);
        repo.page(id,false,page).whenComplete((rows,e)->main(()->{
            if(player(id)!=p||!canBrowse(p)||!Objects.equals(requests.get(id),ticket))return;
            if(e!=null){msg(p,"§cПочта недоступна.");getLogger().error("Could not read gear mail",e);return;}
            if(textOnly){
                msg(p,"§eПочта: страница "+(rows.index()+1));for(var row:rows.orders())msg(p,row.id()+" §f"+row.sku()+" §7"+row.state()+" §6"+row.cost()+" NXCoins");
                if(rows.orders().isEmpty())msg(p,"§7Заказов нет.");
                if(rows.next())msg(p,"§7Следующая: /donorgear mail "+(rows.index()+2)+" list");return;
            }
            List<ChestUI.Button> b=new ArrayList<>();
            for(int i=0;i<rows.orders().size();i++){
                GearRepository.Order row=rows.orders().get(i);GearCatalog.Product product=GearCatalog.product(row.sku());
                int slot=SLOTS[i];String name=product==null?row.sku():product.name();
                b.add(new ChestUI.Button(slot,product==null?339:product.itemId(),name+" §7["+state(row.state())+"]",
                    row.state()==GearRepository.State.READY?q->orderView(q,row):null,
                    "§7ID: "+row.id(),"§6Цена: "+row.cost()+" NXCoins",
                    row.state()==GearRepository.State.READY?"§aНажмите — получить/вернуть":row.state()==GearRepository.State.DELIVERING?"§cСпорная выдача, обратитесь к администратору":"§7Завершено"));
            }
            if(rows.orders().isEmpty())b.add(new ChestUI.Button(22,340,"§7Заказов нет",null));
            if(rows.index()>0)b.add(new ChestUI.Button(46,262,"§7Предыдущая",q->mail(q,rows.index()-1,false)));
            if(rows.next())b.add(new ChestUI.Button(52,262,"§7Следующая",q->mail(q,rows.index()+1,false)));
            b.add(new ChestUI.Button(45,262,"§7К магазину",this::menu));ui.open(p,"§5✦ ПОЧТА • "+(rows.index()+1),b);
        }));
    }
    private static String state(GearRepository.State s){return switch(s){case READY->"готов";case DELIVERING->"проверка";case DELIVERED->"получен";case REFUNDED->"возврат";};}
    private void orderView(Player p,GearRepository.Order row){
        if(!canBrowse(p))return;
        GearCatalog.Product product=GearCatalog.product(row.sku());
        List<ChestUI.Button> b=new ArrayList<>();
        if(product!=null)b.add(new ChestUI.Button(13,items.preview(product),product.name(),null,"§7ID: "+row.id()));
        b.add(new ChestUI.Button(21,133,"§aПолучить",q->claim(q,row.id()),"§7Выдача в свободную ячейку"));
        b.add(new ChestUI.Button(23,266,"§eВернуть "+row.cost()+" NXCoins",q->refund(q,row.id()),"§7Только невыданный заказ","§7Нажмите для подтверждения"));
        b.add(new ChestUI.Button(45,262,"§7Назад",q->mail(q,0,false)));ui.open(p,"§5✦ ВАШ ЗАКАЗ",b);
    }
    private boolean hasBuff(Player p,GearCatalog.Product product){
        for(var effect:product.buffs())if(p.hasEffect(effect.id()))return true;
        BuffSession previous=activeBuffs.get(p.getUniqueId());
        return previous!=null&&previous.session()==p&&previous.buffs().entrySet().stream().anyMatch(e->p.getEffect(e.getKey())==e.getValue());
    }
    private Candidate candidate(Player p){
        var held=items.identity(p.getInventory().getItemInHand());
        if(held!=null&&(held.product().category()==GearCatalog.Category.TALISMAN||held.product().category()==GearCatalog.Category.HEAD))return new Candidate(held,false);
        var helmet=items.identity(p.getInventory().getHelmet());
        return helmet!=null&&helmet.product().category()==GearCatalog.Category.HEAD?new Candidate(helmet,true):null;
    }
    private Map<Integer,Effect> applyBuffs(Player p,GearCatalog.Product product,boolean combatAllowed){
        Map<Integer,Effect> applied=new HashMap<>();
        for(var buff:product.buffs()){
            if(p.hasEffect(buff.id()))continue;
            Effect effect=Effect.getEffect(buff.id());if(effect==null)continue;
            effect.setAmplifier(buff.amplifier()).setDuration(buff.seconds()*20);
            p.addEffect(effect,EntityPotionEffectEvent.Cause.PLUGIN);
            if(p.getEffect(buff.id())==effect)applied.put(buff.id(),effect);
        }
        if(!applied.isEmpty())activeBuffs.put(p.getUniqueId(),new BuffSession(p,applied,combatAllowed));
        return applied;
    }
    private void activate(Player p){
        if(!canActivate(p)){msg(p,!p.isSurvival()?"§eДля активации перейдите в режим выживания.":"§eАктивация головы/талисмана недоступна на спавне, в бою, данже и на арене.");return;}
        Candidate selected=candidate(p);
        if(selected==null){msg(p,"§eВозьмите подлинный талисман/голову NEXORA в руку или наденьте голову.");return;}
        var identity=selected.identity();GearCatalog.Product product=identity.product();UUID id=p.getUniqueId();
        if(hasBuff(p,product)){msg(p,"§eДождитесь окончания действующих эффектов. Бонусы NEXORA не складываются.");return;}
        if(!start(p))return;
        repo.activate(id,identity.serial(),product.sku()).whenComplete((a,e)->main(()->{
            if(e!=null){fail(id,"activation "+identity.serial(),e);return;}
            if(a.result()!=GearRepository.Result.OK){finish(id);msg(player(id),a.result()==GearRepository.Result.WAIT?"§eПерезарядка: "+a.waitSeconds()+" сек.":translate(a.result()));return;}
            Player q=player(id);
            Candidate current=q==p&&canActivate(q)?candidate(q):null;
            if(!selected.equals(current)||hasBuff(q,product)){
                repo.releaseActivation(id,identity.serial(),a.token()).whenComplete((ignored,error)->main(()->{
                    finish(id);if(error!=null)getLogger().error("Could not release unused gear cooldown",error);msg(player(id),"§eПредмет не активирован: предмет или состояние изменились.");
                }));return;
            }
            if(applyBuffs(q,product,false).isEmpty()){
                repo.releaseActivation(id,identity.serial(),a.token()).whenComplete((ignored,error)->main(()->{
                    finish(id);if(error!=null)getLogger().error("Could not release unused gear cooldown",error);msg(player(id),"§eЭффект отменён ядром или другим плагином.");
                }));return;
            }
            finish(id);msg(q,"§aАктивировано: "+product.name()+" §7• откат "+product.cooldown()+" сек.");
        }));
    }
    /** Called after a genuine potion-use event. Replace the vanilla consumption with one durable,
     * signed serial reservation + bottle save. No effect is applied before the item is removed. */
    private void drink(Player p,GearItems.Identity signed){
        if(!canConsume(p)||!getServer().shouldSavePlayerData()){msg(p,"§eЭликсиры NEXORA недоступны здесь или сохранение выключено.");return;}
        UUID who=p.getUniqueId();if(!busy.add(who)){msg(p,"§eДождитесь завершения предыдущей операции.");return;}
        int slot=p.getInventory().getHeldItemIndex();Item original=p.getInventory().getItemInHand().clone();
        if(!signed.equals(items.identity(original))){finish(who);return;}
        GearCatalog.Product product=signed.product();
        repo.beginConsume(who,signed.serial(),product.sku()).whenComplete((a,e)->main(()->{
            if(e!=null){fail(who,"consume reserve "+signed.serial(),e);return;}
            if(a.result()!=GearRepository.Result.OK){finish(who);msg(player(who),"§cЭликсир уже использован или ещё проверяется.");return;}
            Player q=player(who);
            if(q!=p||!canConsume(q)||!getServer().shouldSavePlayerData()||q.getInventory().getHeldItemIndex()!=slot||
                !q.getInventory().getItem(slot).equalsExact(original)){
                repo.releaseConsume(who,signed.serial(),a.token()).whenComplete((none,error)->main(()->{
                    finish(who);if(error!=null)getLogger().error("Could not release untouched potion",error);msg(player(who),"§eЗелье не выпито: предмет или состояние изменились.");
                }));return;
            }
            // Inventory mutation may have succeeded even on an exception: never make the serial
            // reusable or refund after this point. No effects until a verified persisted bottle.
            try{
                Item bottle=Item.get(ItemID.GLASS_BOTTLE,0,1);
                if(!q.getInventory().setItem(slot,bottle)||!q.getInventory().getItem(slot).equalsExact(bottle)||
                    !items.saveSlotVerified(q,a.token(),slot,bottle)){fail(who,"uncertain potion removal "+signed.serial(),new IllegalStateException("Potion save not verified"));return;}
                Potion potion=Potion.getPotion(product.meta());
                if(potion==null){fail(who,"potion unsupported after consume "+signed.serial(),new IllegalStateException("Potion unavailable"));return;}
                potion.setSplash(false).applyPotion(q);
                if(!hasBuff(q,product))applyBuffs(q,product,true);
                repo.finishConsume(who,signed.serial(),a.token()).whenComplete((ok,error)->main(()->{
                    if(error!=null||!Boolean.TRUE.equals(ok)){fail(who,"finalize potion "+signed.serial(),error==null?new IllegalStateException("Reservation mismatch"):error);return;}
                    finish(who);msg(player(who),"§aЭликсир NEXORA выпит. Доп. эффект действует, если не конфликтует с текущими бонусами.");
                }));
            }catch(RuntimeException ex){fail(who,"uncertain potion "+signed.serial(),ex);}
        }));
    }
    private void removeBuffs(Player p){
        BuffSession session=activeBuffs.get(p.getUniqueId());
        if(session==null||session.session()!=p)return;
        activeBuffs.remove(p.getUniqueId());
        // Never remove effects acquired from a beacon, potion or other plugin after activation.
        session.buffs().forEach((id,effect)->{if(p.getEffect(id)==effect)p.removeEffect(id,null);});
    }
    private void tickBuffs(){
        long now=System.currentTimeMillis();
        runeNext.values().removeIf(t->t<=now);
        for(UUID id:List.copyOf(mobRunes.keySet())){
            MobRune rune=mobRunes.get(id);if(rune==null)continue;
            EntityLiving mob=rune.entity();
            if(mob.isClosed()||!mob.isAlive()||mob.getEffect(rune.effect().getId())!=rune.effect()||now>=rune.expires()||protectedArea(mob)){
                mobRunes.remove(id);if(!mob.isClosed()&&mob.isAlive()&&mob.getEffect(rune.effect().getId())==rune.effect())mob.removeEffect(rune.effect().getId(),null);
            }
        }
        for(UUID id:List.copyOf(activeBuffs.keySet())){
            Player p=player(id);if(p==null){BuffSession session=activeBuffs.get(id);if(session!=null)removeBuffs(session.session());continue;}
            BuffSession session=activeBuffs.get(id);
            if(session!=null&&(!canConsume(p)||(!session.combatAllowed()&&pvp.inCombat(p)))){removeBuffs(p);continue;}
            if(session!=null){if(session.session()!=p){removeBuffs(session.session());continue;}
                Map<Integer,Effect> effects=session.buffs();effects.entrySet().removeIf(e->p.getEffect(e.getKey())!=e.getValue());if(effects.isEmpty())activeBuffs.remove(id);}
        }
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void interact(PlayerInteractEvent e){
        if(e.getAction()!=PlayerInteractEvent.Action.RIGHT_CLICK_AIR&&e.getAction()!=PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK)return;
        var id=items.identity(e.getPlayer().getInventory().getItemInHand());
        if(id==null||id.product().category()!=GearCatalog.Category.TALISMAN)return;
        e.setCancelled(true);activate(e.getPlayer());
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void consume(PlayerItemConsumeEvent e){
        var id=items.identity(e.getItem());
        if(id==null||id.product().category()!=GearCatalog.Category.POTION)return;
        // The real ItemPotion event is fired before vanilla inventory mutation. Intercept it so
        // Nukkit cannot also consume/apply the same signed bottle; only the journaled path proceeds.
        e.setCancelled(true);
        var held=items.identity(e.getPlayer().getInventory().getItemInHand());
        if(!id.equals(held))return;
        drink(e.getPlayer(),id);
    }
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true)
    public void teleport(PlayerTeleportEvent e){if(protectedArea(e.getTo()))removeBuffs(e.getPlayer());}
    @EventHandler(priority=EventPriority.LOWEST)
    public void quit(PlayerQuitEvent e){removeBuffs(e.getPlayer());requests.remove(e.getPlayer().getUniqueId());}
    @EventHandler(priority=EventPriority.MONITOR)
    public void death(PlayerDeathEvent e){removeBuffs(e.getEntity());}
    @EventHandler(priority=EventPriority.HIGH,ignoreCancelled=true)
    public void damage(EntityDamageEvent e){
        if(!active||e.getFinalDamage()<=0||protectedArea(e.getEntity()))return;
        if(e instanceof EntityDamageByEntityEvent by&&by.getCause()==EntityDamageEvent.DamageCause.ENTITY_ATTACK&&
            by.getDamager() instanceof Player p&&p!=e.getEntity()&&canBonus(p)&&p.getLevel()==e.getEntity().getLevel()){
            var signed=items.identity(p.getInventory().getItemInHand());
            if(signed!=null&&signed.product().category()==GearCatalog.Category.WEAPON){
                double extra=GearCatalog.weaponExtra(signed.product(),e.getDamage(),e.getFinalDamage());
                if(extra>0)e.setDamage((float)(e.getDamage()+extra),EntityDamageEvent.DamageModifier.BASE);
            }
        }
        if(!(e.getEntity() instanceof Player victim)||!canBonus(victim))return;
        if(!Set.of(EntityDamageEvent.DamageCause.ENTITY_ATTACK,EntityDamageEvent.DamageCause.PROJECTILE,EntityDamageEvent.DamageCause.BLOCK_EXPLOSION,
            EntityDamageEvent.DamageCause.ENTITY_EXPLOSION,EntityDamageEvent.DamageCause.FALL,EntityDamageEvent.DamageCause.FIRE,EntityDamageEvent.DamageCause.FIRE_TICK,
            EntityDamageEvent.DamageCause.LAVA,EntityDamageEvent.DamageCause.CONTACT).contains(e.getCause()))return;
        int extraLevels=0;Set<UUID> seen=new HashSet<>();
        for(Item item:victim.getInventory().getArmorContents()){
            var signed=items.identity(item);
            if(signed!=null&&signed.product().category()==GearCatalog.Category.ARMOR&&seen.add(signed.serial()))extraLevels+=signed.product().extension();
        }
        double reduction=GearCatalog.armorExtra(extraLevels,e.getFinalDamage());
        if(reduction>0)e.setDamage((float)(e.getDamage(EntityDamageEvent.DamageModifier.ARMOR_ENCHANTMENTS)-reduction),EntityDamageEvent.DamageModifier.ARMOR_ENCHANTMENTS);
    }
    private boolean hasGearBuff(Player p){
        BuffSession session=activeBuffs.get(p.getUniqueId());
        return session!=null&&session.session()==p&&session.buffs().entrySet().stream().anyMatch(e->p.getEffect(e.getKey())==e.getValue());
    }
    private boolean acceptsRune(EntityLiving affected,GearCatalog.Buff buff){
        if(affected==null||affected.isClosed()||!affected.isAlive()||protectedArea(affected)||affected.hasEffect(buff.id()))return false;
        if(affected instanceof Player p)return canBonus(p)&&!hasGearBuff(p)&&!busy.contains(p.getUniqueId());
        MobRune old=mobRunes.get(affected.getUniqueId());
        if(old!=null&&old.entity()==affected&&affected.getEffect(old.effect().getId())==old.effect())return false;
        return mobRunes.size()<512;
    }
    private GearItems.Identity activeGear(Player p,int slot){
        Item item=slot<0?p.getInventory().getItemInHand():p.getInventory().getArmorItem(slot);
        return items.identity(item);
    }
    private boolean validPlan(RunePlan plan){
        Player owner=plan.owner();EntityLiving affected=plan.affected();
        if(!canBonus(owner)||!owner.isAlive()||hasGearBuff(owner)||busy.contains(owner.getUniqueId())||
            !plan.gear().equals(activeGear(owner,plan.slot()))||!acceptsRune(affected,plan.gear().product().rune().buff()))return false;
        if(owner.getLevel()!=affected.getLevel()||owner.getLevel()!=plan.hit().getLevel()||protectedArea(plan.hit()))return false;
        // Offensive effects cannot use stale ranged contacts or remote entities.
        if(plan.slot()<0&&owner.distanceSquared(plan.hit())>64)return false;
        return true;
    }
    private boolean applyRune(RunePlan plan){
        if(!validPlan(plan))return false;
        var rune=plan.gear().product().rune();var buff=rune.buff();EntityLiving affected=plan.affected();
        Effect effect=Effect.getEffect(buff.id());if(effect==null)return false;
        effect.setAmplifier(buff.amplifier()).setDuration(buff.seconds()*20);
        affected.addEffect(effect,EntityPotionEffectEvent.Cause.PLUGIN);
        if(affected.getEffect(buff.id())!=effect)return false;
        if(affected instanceof Player p){
            activeBuffs.put(p.getUniqueId(),new BuffSession(p,new HashMap<>(Map.of(buff.id(),effect)),true));
            if(p!=plan.owner())msg(p,"§dРуна "+rune.name()+" §7• "+buff.label()+" "+buff.seconds()+" сек.");
        }else mobRunes.put(affected.getUniqueId(),new MobRune(affected,effect,System.currentTimeMillis()+buff.seconds()*1000L+1000L));
        msg(plan.owner(),"§d✦ "+rune.name()+" §7• "+buff.label()+" "+buff.seconds()+" сек. §8("+rune.cooldown()+"с откат)");
        return true;
    }
    private void queueRune(RunePlan plan,EntityDamageEvent event){
        UUID who=plan.owner().getUniqueId();long now=System.currentTimeMillis();
        if(runeNext.getOrDefault(who,0L)>now||!validPlan(plan)||!runePending.add(who))return;
        runeNext.put(who,now+1500);
        // Final Nukkit event acceptance is confirmed on the following tick; cancelled hits do not trigger buffs.
        try{getServer().getScheduler().scheduleDelayedTask(this,()->{
            if(!active||event.isCancelled()||!Float.isFinite(event.getFinalDamage())||event.getFinalDamage()<1||plan.hit().getLastDamageCause()!=event||
                player(who)!=plan.owner()||!validPlan(plan)){runePending.remove(who);return;}
            var product=plan.gear().product();UUID item=plan.gear().serial();
            repo.triggerRune(who,item,product.sku()).whenComplete((a,e)->main(()->{
                if(e!=null){runePending.remove(who);runeNext.put(who,System.currentTimeMillis()+5000);getLogger().error("Could not reserve gear rune",e);return;}
                if(a.result()!=GearRepository.Result.OK){runePending.remove(who);
                    if(a.result()==GearRepository.Result.WAIT)runeNext.put(who,System.currentTimeMillis()+Math.clamp(a.waitSeconds(),1,45)*1000L);
                    else runeNext.put(who,System.currentTimeMillis()+5000);
                    return;
                }
                boolean used=false;
                try{
                    if(player(who)==plan.owner()&&!event.isCancelled()&&validPlan(plan))used=applyRune(plan);
                }catch(RuntimeException ex){
                    // An effect may have been partly applied; never unlock a potentially consumed cooldown.
                    runePending.remove(who);runeNext.put(who,System.currentTimeMillis()+product.rune().cooldown()*1000L);
                    getLogger().error("Gear rune effect uncertain; cooldown preserved",ex);return;
                }
                if(used){
                    runePending.remove(who);runeNext.put(who,System.currentTimeMillis()+product.rune().cooldown()*1000L);return;
                }
                // No effect happened; release exactly this reservation, not another player's/serial's timer.
                repo.releaseRune(who,item,a.token()).whenComplete((none,error)->main(()->{
                    runePending.remove(who);runeNext.put(who,System.currentTimeMillis()+1500);
                    if(error!=null)getLogger().error("Could not release unused rune reservation",error);
                }));
            }));
        },1);}catch(RuntimeException ex){runePending.remove(who);getLogger().error("Could not schedule gear rune",ex);}
    }
    /** Separate from the prior damage-extension hook: actual positive accepted hits only. */
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true)
    public void runes(EntityDamageEvent e){
        if(!active||e.isCancelled()||!Float.isFinite(e.getFinalDamage())||e.getFinalDamage()<1||protectedArea(e.getEntity()))return;
        if(e instanceof EntityDamageByEntityEvent by&&e.getCause()==EntityDamageEvent.DamageCause.ENTITY_ATTACK&&
           e.getEntity() instanceof EntityLiving victim&&by.getDamager() instanceof Player p&&p!=victim&&canBonus(p)){
            var id=activeGear(p,-1);
            if(id!=null&&id.product().category()==GearCatalog.Category.WEAPON&&id.product().rune()!=null&&
                id.product().rune().trigger().accepts(e.getCause().name())){
                var rune=id.product().rune();
                queueRune(new RunePlan(p,rune.target()?victim:p,victim,id,-1),e);
            }
        }
        if(!(e.getEntity() instanceof Player p)||!canBonus(p))return;
        // Armor slots have distinct triggers (helmet fire, chest melee, leggings projectile, boots fall).
        // If a nonstandard item somehow shares a trigger, highest tier first; only one candidate.
        RunePlan best=null;
        for(int slot=0;slot<4;slot++){
            var id=activeGear(p,slot);
            if(id==null||id.product().category()!=GearCatalog.Category.ARMOR||id.product().rune()==null||
                !id.product().rune().trigger().accepts(e.getCause().name()))continue;
            RunePlan next=new RunePlan(p,p,p,id,slot);
            if(validPlan(next)&&(best==null||id.product().tier()>best.gear().product().tier()))best=next;
        }
        if(best!=null)queueRune(best,e);
    }
    private void inspect(Player p){
        if(!active||!p.isOnline())return;
        List<GearItems.Identity> found=new ArrayList<>();Set<UUID> seen=new HashSet<>();
        for(int slot=-1;slot<4;slot++){
            var id=activeGear(p,slot);if(id!=null&&seen.add(id.serial()))found.add(id);
        }
        if(found.isEmpty()){msg(p,"§7Держите предмет NEXORA или наденьте его для просмотра свойств.");return;}
        msg(p,"§dАктуальные эффекты экипировки (включая ранее купленные предметы):");
        for(var id:found){var product=id.product();msg(p,product.name());for(String line:items.lore(product))p.sendMessage(line);}
    }
    private static UUID parseId(String raw){try{UUID id=UUID.fromString(raw);return raw.equalsIgnoreCase(id.toString())?id:null;}catch(RuntimeException e){return null;}}
    private static int page(String raw){try{return Math.clamp(Integer.parseInt(raw)-1,0,1000);}catch(RuntimeException e){return 0;}}
    @Override public boolean onCommand(CommandSender s,Command cmd,String label,String[] a){
        if(cmd.getName().equals("gearadmin")){
            if(!s.hasPermission("nexora.donorgear.admin"))return true;
            if(a.length>=1&&a[0].equalsIgnoreCase("review")&&a.length<=2){
                int page=a.length==2?page(a[1]):0;repo.page(null,true,page).whenComplete((rows,e)->main(()->{
                    if(e!=null){msg(s,"§cЖурнал не прочитан.");return;}
                    msg(s,"§eСпорные/выполняющиеся выдачи: страница "+(rows.index()+1));
                    for(var row:rows.orders())msg(s,row.id()+" "+row.sku()+" "+row.cost()+" NXCoins owner="+row.owner()+" marker="+row.marker());
                    if(rows.orders().isEmpty())msg(s,"§aСпорных выдач нет.");
                    if(rows.next())msg(s,"§7/gearadmin review "+(rows.index()+2));
                }));
            }else if(a.length>=1&&a.length<=2&&a[0].equalsIgnoreCase("consumereview")){
                int index=a.length==2?page(a[1]):0;repo.consumeReviews(index).whenComplete((rows,e)->main(()->{
                    if(e!=null){msg(s,"§cНе удалось прочитать журнал зелий.");return;}
                    msg(s,"§eЗарезервированные/спорные употребления: страница "+(index+1));
                    for(var row:rows)msg(s,row.serial()+" holder="+row.holder()+" marker="+row.token()+" at="+row.reserved());
                    if(rows.isEmpty())msg(s,"§aСпорных записей нет.");
                }));
            }else if(a.length==1&&a[0].equalsIgnoreCase("status")){
                msg(s,"§aОружейная активна: "+GearCatalog.products().size()+" фиксированных товаров; подпись и журнал готовы.");
                for(var category:GearCatalog.Category.values())msg(s,"§7"+category.title+": "+GearCatalog.products(category).size());
                msg(s,"§7Native cap: sharpness 5 / protection 4; 18 combat runes; all custom extensions only in survival outside protected worlds.");
            }else if(a.length==2&&a[0].equalsIgnoreCase("verify")&&parseId(a[1])!=null){
                UUID order=parseId(a[1]);repo.lookup(order).whenComplete((row,error)->main(()->{
                    if(!s.hasPermission("nexora.donorgear.admin"))return;
                    if(error!=null||row==null||row.state()!=GearRepository.State.DELIVERING){msg(s,"§eНет такой спорной выдачи.");return;}
                    if(busy.contains(row.owner())||System.currentTimeMillis()-row.updated()<20000){msg(s,"§eОперация ещё выполняется; повторите позже.");return;}
                    boolean proof=false;try{proof=items.persistedDelivered(getServer(),row);}catch(RuntimeException ex){getLogger().error("Cannot read gear delivery proof",ex);}
                    if(!proof){msg(s,"§cНа диске нет однозначного подтверждения. Выдача остаётся спорной; не повторять и не возвращать автоматически.");return;}
                    repo.complete(row.owner(),row.id(),row.marker()).whenComplete((out,e)->main(()->{
                        if(e!=null||out.result()!=GearRepository.Result.OK){msg(s,"§cЗапись не изменена; повторите проверку.");return;}
                        getLogger().info("Gear delivery proof verified by "+s.getName()+": "+row.id());msg(s,"§aВыдача подтверждена сохранённой копией предмета. Ничего дополнительно не выдано.");
                    }));
                }));
            }else msg(s,"§e/gearadmin status | review [страница] | verify <ID> | consumereview [страница]");return true;
        }
        if(!(s instanceof Player p)){msg(s,"Только игрок.");return true;}
        if(a.length==0){menu(p);return true;}
        switch(a[0].toLowerCase(Locale.ROOT)){
            case "list" -> {
                if(!canBrowse(p)){msg(p,"§eМагазин недоступен.");break;}
                GearCatalog.Category cat=a.length>1?GearCatalog.Category.parse(a[1]):null;
                if(a.length>1&&cat==null){msg(p,"§eКатегории: weapon armor potion head talisman");break;}
                var goods=cat==null?GearCatalog.products():GearCatalog.products(cat);
                for(var product:goods)msg(p,"§7"+product.sku()+" §f"+product.name()+" §6"+product.cost()+" NXCoins");
                msg(p,"§7Купить: /donorgear buy <ID> confirm");
            }
            case "buy" -> {
                GearCatalog.Product product=a.length>=2?GearCatalog.product(a[1]):null;
                if(product==null){msg(p,"§e/donorgear list — товары");break;}
                if(a.length==2)confirm(p,product);
                else if(a.length==3&&a[2].equalsIgnoreCase("confirm"))buy(p,product);
                else msg(p,"§e/donorgear buy <ID> confirm");
            }
            case "mail" -> {if(a.length>3){msg(p,"§e/donorgear mail [страница] [list]");break;}boolean textual=(a.length>=2&&a[a.length-1].equalsIgnoreCase("list"));int index=a.length>=2&&!a[1].equalsIgnoreCase("list")?page(a[1]):0;mail(p,index,textual);}
            case "claim" -> {UUID id=a.length==2?parseId(a[1]):null;if(id!=null)claim(p,id);else msg(p,"§e/donorgear claim <полный ID заказа>");}
            case "refund" -> {UUID id=a.length==3&&a[2].equalsIgnoreCase("confirm")?parseId(a[1]):null;if(id!=null)refund(p,id);else msg(p,"§e/donorgear refund <полный ID> confirm");}
            case "activate" -> {if(a.length==1)activate(p);else msg(p,"§e/donorgear activate");}
            case "inspect" -> {if(a.length==1)inspect(p);else msg(p,"§e/donorgear inspect");}
            case "weapon","armor","potion","head","talisman" -> category(p,GearCatalog.Category.parse(a[0]));
            default -> msg(p,"§e/donorgear [list|buy|mail|claim|refund|activate|inspect]");
        }return true;
    }
    @Override public void onDisable(){
        active=false;for(BuffSession session:List.copyOf(activeBuffs.values()))removeBuffs(session.session());
        activeBuffs.clear();
        for(MobRune rune:List.copyOf(mobRunes.values()))if(!rune.entity().isClosed()&&rune.entity().getEffect(rune.effect().getId())==rune.effect())rune.entity().removeEffect(rune.effect().getId(),null);
        mobRunes.clear();runePending.clear();runeNext.clear();busy.clear();requests.clear();
    }
}
