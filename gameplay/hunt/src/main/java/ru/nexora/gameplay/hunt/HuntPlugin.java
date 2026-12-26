package ru.nexora.gameplay.hunt;

import cn.nukkit.Player;
import cn.nukkit.command.*;
import cn.nukkit.entity.Entity;
import cn.nukkit.event.*;
import cn.nukkit.event.entity.*;
import cn.nukkit.event.player.PlayerQuitEvent;
import cn.nukkit.level.Position;
import cn.nukkit.math.SimpleAxisAlignedBB;
import cn.nukkit.nbt.tag.CompoundTag;
import cn.nukkit.plugin.PluginBase;
import ru.nexora.gameplay.ui.ChestUI;
import ru.nexora.nukkit.NexoraPlugin;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;
import static ru.nexora.gameplay.hunt.HuntCatalog.*;
import static ru.nexora.gameplay.hunt.HuntRepository.*;

public final class HuntPlugin extends PluginBase implements Listener {
    static final String NATURAL="nx_hunt_natural",ELITE="nx_hunt_elite", ELITE_MAX="nx_hunt_elite_max", COUNTED="nx_hunt_counted";
    private NexoraPlugin foundation;private ChestUI ui;private HuntRepository repo;
    private Set<String> excluded=Set.of();private int eliteChance;
    private final List<Kill> pending=new ArrayList<>();
    private final Set<UUID> busy=new HashSet<>();private final Map<UUID,Long> requests=new HashMap<>();
    private long serial;private CompletableFuture<Void> writes=CompletableFuture.completedFuture(null);
    private String pruneDay;private volatile boolean active;

    @Override public void onEnable(){
        foundation=(NexoraPlugin)getServer().getPluginManager().getPlugin("NEXORA");
        ui=(ChestUI)getServer().getPluginManager().getPlugin("NEXORA_UI");
        saveDefaultConfig();
        var exclusions=new HashSet<>(getConfig().getStringList("excluded-worlds"));
        exclusions.addAll(Set.of("nexora_dungeon","nexora_event_arena"));excluded=Set.copyOf(exclusions);
        eliteChance=Math.clamp(getConfig().getInt("elite-chance-percent",4),0,10);
        try{
            repo=new HuntRepository(foundation.gameplayDatabase());
            repo.initialize().get(15,TimeUnit.SECONDS);
            pruneDay=dayOf(repo.now());repo.prune(pruneDay).get(15,TimeUnit.SECONDS);
        }catch(Exception e){getLogger().error("Could not initialize hunt storage",e);getServer().getPluginManager().disablePlugin(this);return;}
        active=true;
        getServer().getPluginManager().registerEvents(this,this);
        // Worlds/chunks may already contain durable elite mobs from before the plugin enabled.
        for(var level:getServer().getLevels().values())for(Entity mob:level.getEntities())restoreExisting(mob);
        getServer().getScheduler().scheduleRepeatingTask(this,this::flush,20);
        getLogger().info("NEXORA Hunt ready: contracts, elite mobs, hunter ranks, bestiary");
    }
    private boolean worldAllowed(Position p){return p!=null&&p.getLevel()!=null&&!excluded.contains(p.getLevel().getFolderName());}
    private boolean eligible(Player p){return active&&p.isOnline()&&p.isSurvival()&&worldAllowed(p);}
    private static Species species(Entity e){return e==null?null:Species.match(e.getClass().getSimpleName());}

    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true)
    public void naturalSpawn(CreatureSpawnEvent e){
        if(!active||e.getReason()!=CreatureSpawnEvent.SpawnReason.NATURAL||!worldAllowed(e.getPosition()))return;
        // Nukkit-MOT's SpawnerTask creates the entity before NATURAL event, passing its exact namedTag.
        // Match by reference, not street position alone; spawner/egg/plugin mobs never receive credit.
        Position p=e.getPosition();CompoundTag tag=e.getCompoundTag();
        if(tag==null)return;
        for(Entity mob:p.getLevel().getNearbyEntities(new SimpleAxisAlignedBB(p.x-3,p.y-3,p.z-3,p.x+3,p.y+3,p.z+3))){
            if(mob.namedTag!=tag||mob.getNetworkId()!=e.getEntityNetworkId()||!mob.isAlive()||mob.closed)continue;
            Species species=species(mob);if(species==null)return;
            tag.putBoolean(NATURAL,true);
            if(!tag.getBoolean(ELITE)&&species.canBeElite&&eliteChance>0&&mob.getRealMaxHealth()>0&&mob.getRealMaxHealth()<=60&&ThreadLocalRandom.current().nextInt(100)<eliteChance){
                int max=Math.min(90,Math.max(mob.getRealMaxHealth()+4,(int)Math.ceil(mob.getRealMaxHealth()*1.5)));
                tag.putBoolean(ELITE,true);tag.putInt(ELITE_MAX,max);
                applyElite(mob,species,true);
            }
            return;
        }
    }
    @EventHandler(priority=EventPriority.MONITOR)
    public void restoreElite(EntitySpawnEvent e){
        restoreExisting(e.getEntity());
    }
    private void restoreExisting(Entity mob){
        Species kind=species(mob);
        if(!active||kind==null||!kind.canBeElite||mob.namedTag==null||!worldAllowed(mob)||!mob.namedTag.getBoolean(NATURAL)||!mob.namedTag.getBoolean(ELITE))return;
        // EntitySpawnEvent happens during construction. BaseEntity resets health to full *after* that event.
        // Capture the persisted HP before the constructor finishes, restore the cap now, and clamp next tick.
        float saved=mob.namedTag.contains("Health")?mob.namedTag.getFloat("Health"):Float.NaN;
        applyElite(mob,kind,false);
        if(Float.isFinite(saved)&&saved>0)getServer().getScheduler().scheduleDelayedTask(this,()->{
            if(!active||mob.closed||!mob.isAlive())return;
            applyElite(mob,kind,false);
            if(mob.getHealth()>saved)mob.setHealth(saved);
        },1);
    }
    static void applyElite(Entity mob,Species kind,boolean heal){
        int max=mob.namedTag.getInt(ELITE_MAX);
        if(max<1||max>90||mob.closed||!mob.isAlive())return;
        mob.setMaxHealth(Math.max(mob.getRealMaxHealth(),max));
        if(heal)mob.setHealth(mob.getMaxHealth());
        mob.setNameTag("§5§l✦ ЭЛИТА §r§d"+kind.title);
        mob.setNameTagVisible(true);mob.setNameTagAlwaysVisible(true);
    }

    @EventHandler(priority=EventPriority.MONITOR)
    public void death(EntityDeathEvent e){
        Entity mob=e.getEntity();Species kind=species(mob);
        if(!active||kind==null||mob.namedTag==null||!mob.namedTag.getBoolean(NATURAL)||mob.namedTag.getBoolean(COUNTED)||!worldAllowed(mob))return;
        if(!(mob.getLastDamageCause() instanceof EntityDamageByEntityEvent d)||d.isCancelled()||!(d.getDamager() instanceof Player p)||!eligible(p))return;
        // Mark this exact entity death only once, even if an external plugin repeats a death event.
        mob.namedTag.putBoolean(COUNTED,true);
        boolean elite=mob.namedTag.getBoolean(ELITE);
        pending.add(new Kill(p.getUniqueId(),kind,elite,repo.now()));
        if(elite)p.sendPopup("§5✦ §dЭлита побеждена!");
        if(pending.size()>=256)flush();
    }

    private void flush(){
        if(repo==null)return;
        if(!pending.isEmpty()){
            List<Kill> batch=List.copyOf(pending);pending.clear();
            writes=repo.record(batch);writes.exceptionally(e->{getLogger().error("Hunt progress could not save",e);return null;});
        }
        String day=dayOf(repo.now());
        if(!Objects.equals(day,pruneDay)){
            pruneDay=day;writes=repo.prune(day);writes.exceptionally(e->{getLogger().error("Could not prune old hunts",e);return null;});
        }
    }
    @Override public void onDisable(){
        if(active){flush();try{writes.get(10,TimeUnit.SECONDS);}catch(Exception e){getLogger().error("Could not finish saving hunts",e);}}
        active=false;busy.clear();requests.clear();
    }
    @EventHandler public void quit(PlayerQuitEvent e){UUID id=e.getPlayer().getUniqueId();requests.remove(id);busy.remove(id);}
    private void main(Runnable action){if(active)try{getServer().getScheduler().scheduleTask(this,action);}catch(RuntimeException ignored){}}
    private void msg(Player p,String str){p.sendMessage("§5§lNEXORA §r§8» §r"+str);}
    private String time(Active a){
        long secs=Math.max(0,a.deadline()-repo.now().getEpochSecond());
        return (secs/60)+" мин. "+(secs%60)+" сек.";
    }
    private String meter(int value,int total){
        int n=Math.clamp(value*10/Math.max(1,total),0,10);
        return "§a"+"■".repeat(n)+"§8"+"■".repeat(10-n)+" §f"+value+"/"+total;
    }
    private String rankLine(Profile profile){
        int r=rank(profile.xp());
        return "§d"+RANK_NAMES[r]+" §8| §f"+profile.xp()+" XP";
    }
    private String nextRank(Profile p){int r=rank(p.xp());return r+1<RANK_XP.length?"§7Следующий ранг: §f"+RANK_NAMES[r+1]+" §8("+RANK_XP[r+1]+" XP)":"§aВысший ранг охоты";}
    private void read(Player p,BiConsumer<Player,Profile> handler){
        UUID id=p.getUniqueId();long ticket=++serial;requests.put(id,ticket);flush();
        repo.read(id).whenComplete((profile,error)->main(()->{
            if(!Objects.equals(requests.get(id),ticket))return;
            Player q=getServer().getPlayer(id).orElse(null);if(q==null)return;
            if(error!=null){getLogger().error("Could not load hunt status",error);msg(q,"§cНе удалось загрузить охоту.");return;}handler.accept(q,profile);
        }));
    }

    private void home(Player p){
        read(p,(q,v)->{
            List<ChestUI.Button> b=new ArrayList<>();
            b.add(new ChestUI.Button(4,276,rankLine(v),r->home(r),nextRank(v),"§7Монстров: §f"+v.kills(),"§7Элит: §d"+v.elites(),"§7Контрактов: §f"+v.contracts(),"§7XP за убийства сегодня: §f"+v.dailyKillXp()+"/"+DAILY_KILL_XP_LIMIT));
            Active a=v.active();
            b.add(new ChestUI.Button(20,267,"§dКонтракты",r->contracts(r),"§7Выбирай цели, получай награды.","§7Лимит сегодня: §f"+v.dailyClaims()+"/"+DAILY_CONTRACT_LIMIT,a==null?"§7Нет активного контракта":"§f"+a.contract().title()+" §b"+a.kills()+"/"+a.contract().goal()));
            long discovery=v.bestiary().values().stream().filter(x->x.kills()>0).count();
            b.add(new ChestUI.Button(22,340,"§bБестиарий",r->bestiary(r),"§7Открыто семейств: §f"+discovery+"/"+Species.values().length,"§7Награды за 5, 25 и 100 убийств."));
            b.add(new ChestUI.Button(24,399,"§5Элитные монстры",r->info(r),"§7Редкие усиленные природные враги.","§d+12 XP вместо +3 XP","§7Не работают со спавнерами/яйцами."));
            b.add(new ChestUI.Button(45,262,"§7Главное меню",r->getServer().dispatchCommand(r,"menu")));
            ui.open(q,"§5✦ NEXORA • ОХОТА",b);
        });
    }
    private void info(Player p){msg(p,"§dОхота: §fтолько естественные враждебные монстры в выживании. Элитные враги имеют увеличенное здоровье и отдельный контракт. Яйца, спавнеры, PvP и мир лобби не засчитываются.");home(p);}
    private void contracts(Player p){
        read(p,(q,v)->{
            List<ChestUI.Button> b=new ArrayList<>();Active a=v.active();boolean running=a!=null&&!a.expired(repo.now());
            b.add(new ChestUI.Button(4,339,"§dКонтракты §f"+v.dailyClaims()+"/"+DAILY_CONTRACT_LIMIT,r->contracts(r),"§7Обновление в 00:00 UTC",rankLine(v)));
            int[] slots={11,13,15,20,22,24};
            for(int i=0;i<CONTRACTS.size();i++){
                Contract task=CONTRACTS.get(i);
                boolean claimed=v.claimedContracts().contains(task.id());
                String status=claimed?"§aСегодня получен":v.xp()<task.unlockXp()?"§7Требуется "+task.unlockXp()+" XP":running?"§7Сначала закончи действующий контракт":v.dailyClaims()>=DAILY_CONTRACT_LIMIT?"§7Дневной лимит":"§aНажми, чтобы принять";
                b.add(new ChestUI.Button(slots[i],claimed?388:task.icon(),"§d"+task.title(),r->accept(r,task,true),"§7"+task.task(),"§7Срок до "+task.minutes()+" мин.",task.reward(),status));
            }
            if(a!=null){
                String status=a.expired(repo.now())?"§cСрок истёк":a.kills()>=a.contract().goal()?"§aПолучить награду":"§7Осталось: §f"+time(a);
                b.add(new ChestUI.Button(31,130,"§bАктивный контракт",r->claim(r,a.token(),true),"§f"+a.contract().title(),meter(a.kills(),a.contract().goal()),a.contract().reward(),status));
                b.add(new ChestUI.Button(33,166,"§cОтказаться",r->confirmAbandon(r,a.token()),"§7Прогресс будет сброшен."));
            }
            b.add(new ChestUI.Button(45,262,"§7Назад",r->home(r)));
            ui.open(q,"§5✦ NEXORA • КОНТРАКТЫ",b);
        });
    }
    private void confirmAbandon(Player p,String token){
        ui.open(p,"§5✦ NEXORA • ОТКАЗ",List.of(
            new ChestUI.Button(20,166,"§cДа, отказаться",r->abandon(r,token,true),"§7Прогресс будет сброшен"),
            new ChestUI.Button(24,388,"§aНет",this::contracts,"§7Продолжить охоту")));
    }
    private void bestiary(Player p){
        read(p,(q,v)->{
            List<ChestUI.Button> b=new ArrayList<>();int[] slots={10,12,14,16,19,21,23,25,28,30,32,34};int index=0;
            b.add(new ChestUI.Button(4,340,"§dБестиарий",r->bestiary(r),"§7Открывай виды и получай награды."));
            for(Species species:Species.values()){
                Progress pr=v.bestiary().get(species);
                long ready=MILESTONES.stream().filter(m->pr.kills()>=m.target()&&!pr.claims().contains(m.target())).count();
                b.add(new ChestUI.Button(slots[index++],pr.kills()==0?339:species.icon,(pr.kills()>0?"§b":"§7")+species.title,r->detail(r,species),"§7Побеждено: §f"+pr.kills(),"§7Наград: §f"+pr.claims().size()+"/"+MILESTONES.size(),ready>0?"§aДоступно наград: "+ready:"§7Нажми для подробностей"));
            }
            b.add(new ChestUI.Button(45,262,"§7Назад",r->home(r)));
            ui.open(q,"§5✦ NEXORA • БЕСТИАРИЙ",b);
        });
    }
    private void detail(Player p,Species species){
        read(p,(q,v)->{
            Progress pr=v.bestiary().get(species);List<ChestUI.Button> b=new ArrayList<>();
            b.add(new ChestUI.Button(4,species.icon,"§d"+species.title,r->detail(r,species),"§7Побеждено: §f"+pr.kills(),"§7Элиты: "+(species.canBeElite?"§aвозможны":"§7нет")));
            for(int i=0;i<MILESTONES.size();i++){
                Milestone m=MILESTONES.get(i);int index=i;boolean got=pr.claims().contains(m.target());
                b.add(new ChestUI.Button(20+i*2,got?388:264,"§dПобеди "+m.target(),r->milestone(r,species,index,true),meter(Math.min(pr.kills(),m.target()),m.target()),m.reward(),got?"§aПолучено":pr.kills()>=m.target()?"§aНажми, чтобы забрать":"§7Продолжай охоту"));
            }
            b.add(new ChestUI.Button(45,262,"§7Назад",r->bestiary(r)));
            ui.open(q,"§5✦ NEXORA • "+species.title,b);
        });
    }

    private void mutate(Player p,Supplier<CompletableFuture<Result>> work,Consumer<Player> reopen,String success,boolean refresh){
        UUID id=p.getUniqueId();if(!busy.add(id))return;flush();
        work.get().whenComplete((result,error)->main(()->{
            busy.remove(id);Player q=getServer().getPlayer(id).orElse(null);if(q==null)return;
            if(error!=null){getLogger().error("Hunt action failed",error);msg(q,"§cДействие не завершено. Попробуй позже.");return;}
            if(result==Result.OK){msg(q,"§a"+success);if(refresh)foundation.refreshPlayerHud(q);}
            else msg(q,switch(result){
                case UNKNOWN->"§cНеизвестная цель.";
                case ACTIVE->"§eУ тебя уже есть активный контракт.";
                case NO_ACTIVE->"§eНет активного контракта.";
                case STALE->"§eКонтракт уже изменился.";
                case EXPIRED->"§eСрок контракта истёк.";
                case LOCKED->"§eНужен более высокий ранг охоты.";
                case LIMIT->"§eДостигнут дневной лимит.";
                case ALREADY->"§eНаграда уже получена.";
                case NOT_READY->"§eЦель пока не выполнена.";
                default->"§eДействие недоступно.";
            });
            if(reopen!=null)reopen.accept(q);
        }));
    }
    private void accept(Player p,Contract task,boolean reopen){mutate(p,()->repo.accept(p.getUniqueId(),task),reopen?this::contracts:null,"Контракт принят!",false);}
    private void claim(Player p,String token,boolean reopen){mutate(p,()->repo.claim(p.getUniqueId(),token),reopen?this::contracts:null,"Награда контракта получена!",true);}
    private void abandon(Player p,String token,boolean reopen){mutate(p,()->repo.abandon(p.getUniqueId(),token),reopen?this::contracts:null,"Контракт отменён.",false);}
    private void milestone(Player p,Species species,int index,boolean reopen){mutate(p,()->repo.milestone(p.getUniqueId(),species,index),reopen?q->detail(q,species):null,"Награда бестиария получена!",true);}
    private void list(Player p,boolean bestiary){
        read(p,(q,v)->{
            msg(q,rankLine(v)+" §8| §7Дневные контракты: §f"+v.dailyClaims()+"/"+DAILY_CONTRACT_LIMIT);
            if(bestiary){for(Species s:Species.values())q.sendMessage("§b"+s.name().toLowerCase(Locale.ROOT)+" §f"+s.title+" §7"+v.bestiary().get(s).kills()+" убийств; наград "+v.bestiary().get(s).claims().size()+"/3");
                q.sendMessage("§7Забрать этап: §f/hunt reward <вид> <5|25|100>");
            }else{
                for(Contract c:CONTRACTS)q.sendMessage("§d"+c.id()+" §f"+c.title()+" §7("+c.goal()+" мобов, требует "+c.unlockXp()+" XP)"+(v.claimedContracts().contains(c.id())?" §aполучен":""));
                if(v.active()!=null){Active a=v.active();q.sendMessage("§bАктивный: "+a.contract().title()+" §f"+a.kills()+"/"+a.contract().goal()+" §7"+time(a));}
                q.sendMessage("§7/hunt accept <id>, /hunt claim, /hunt abandon");
            }
        });
    }
    @Override public boolean onCommand(CommandSender sender,Command command,String label,String[] args){
        if(!(sender instanceof Player p)){sender.sendMessage("Команда доступна игрокам.");return true;}
        if(!active)return true;
        if(args.length==0){if(label.equalsIgnoreCase("bestiary"))bestiary(p);else home(p);return true;}
        switch(args[0].toLowerCase(Locale.ROOT)){
            case "contracts"->contracts(p);
            case "bestiary"->bestiary(p);
            case "status"->read(p,(q,v)->{
                msg(q,rankLine(v)+" §8| §f"+v.kills()+" монстров §8| §d"+v.elites()+" элит");
                Active a=v.active();if(a!=null)msg(q,"§b"+a.contract().title()+" §f"+a.kills()+"/"+a.contract().goal()+" §7"+time(a));
                else msg(q,"§7Нет активного контракта: /hunt contracts");
            });
            case "list"->list(p,args.length==2&&args[1].equalsIgnoreCase("bestiary"));
            case "accept"->{Contract c=args.length==2?contract(args[1].toLowerCase(Locale.ROOT)):null;if(c==null)msg(p,"§7/hunt list — ID контрактов.");else accept(p,c,false);}
            case "claim"->claim(p,null,false);
            case "abandon"->abandon(p,null,false);
            case "reward"->{
                Species s=args.length==3?Species.parse(args[1]):null;int index=-1;
                if(args.length==3)for(int i=0;i<MILESTONES.size();i++)if(args[2].equals(String.valueOf(MILESTONES.get(i).target())))index=i;
                if(s==null||index<0)msg(p,"§7/hunt list bestiary — виды; /hunt reward <вид> <5|25|100>");else milestone(p,s,index,false);
            }
            default->msg(p,"§7/hunt [contracts|bestiary|status|list|accept|claim|abandon]");
        }return true;
    }
}
