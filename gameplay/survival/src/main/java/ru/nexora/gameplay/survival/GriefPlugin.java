package ru.nexora.gameplay.survival;
import cn.nukkit.Player;
import cn.nukkit.block.Block;
import ru.nexora.nukkit.NexoraPlugin;
import ru.nexora.gameplay.ui.ChestUI;
import cn.nukkit.command.*;
import cn.nukkit.item.Item;
import cn.nukkit.level.*;
import cn.nukkit.plugin.PluginBase;
import cn.nukkit.event.*;
import cn.nukkit.event.player.PlayerQuitEvent;
import cn.nukkit.event.player.PlayerJoinEvent;
import java.time.*;
import java.util.concurrent.*;
import java.util.concurrent.ThreadLocalRandom;
import ru.nexora.gameplay.pvp.PvpPlugin;
import java.util.*;
import java.nio.file.*;
import java.io.*;

public final class GriefPlugin extends PluginBase implements Listener {
    private PvpPlugin pvp;
    private ChestUI ui;
    private NexoraPlugin foundation;
    private volatile boolean active;
    private final Map<UUID,Invite> invitations=new HashMap<>();
    private record Invite(String clan,UUID generation,UUID inviter,long until){}
    private final Map<UUID,String> lastNames=new HashMap<>();
    private final Set<String> vaultBusy=new HashSet<>();
    private ClanVault vault;
    private static final int[] CLAN_XP={0,100,300,700};
    private static final int[] CLAN_CAP={8,10,12,16};
    private static final int CONTRIBUTION_SECONDS=900;
    private record ActivityDay(String day, Location last,int seconds){}
    private final Map<UUID,ActivityDay> activity=new HashMap<>();
    private final LinkedHashMap<UUID,RtpRequest> waiting=new LinkedHashMap<>();
    private static final class RtpRequest {
        final Level target;final Location origin;final long expires;
        int attempts,cx,cz;long started;boolean candidate;
        final Set<Long> tried=new HashSet<>();
        RtpRequest(UUID id,Level target,Location origin){this.target=target;this.origin=origin;expires=System.currentTimeMillis()+45000;}
    }
    private int rtpRadius,rtpMin,rtpDelay;
    private final Map<UUID,Long> rtpCooldown=new HashMap<>(),rtpRetry=new HashMap<>();
    private final Set<UUID> transfers=new HashSet<>();
    private Path file;
    private final Properties data=new Properties();
    private final Map<UUID,Long> cooldown=new HashMap<>();
    private int homeDelay,food,wood;
    @Override public void onEnable(){
        pvp=(PvpPlugin)getServer().getPluginManager().getPlugin("NEXORA_PvP");foundation=(NexoraPlugin)getServer().getPluginManager().getPlugin("NEXORA");ui=(ChestUI)getServer().getPluginManager().getPlugin("NEXORA_UI");saveDefaultConfig();
        file=getDataFolder().toPath().resolve("players.properties");
        homeDelay=Math.clamp(getConfig().getInt("home-cooldown-seconds",60),5,600);
        food=Math.clamp(getConfig().getInt("starter-food",16),1,64);
        wood=Math.clamp(getConfig().getInt("starter-wood",16),1,64);
        try{Files.createDirectories(file.getParent());if(Files.exists(file))try(Reader r=Files.newBufferedReader(file)){data.load(r);}}
        catch(IOException e){getLogger().error("Cannot read player state",e);getServer().getPluginManager().disablePlugin(this);return;}
        rtpRadius=Math.clamp(getConfig().getInt("rtp-generation-radius",Math.max(3000,getConfig().getInt("rtp-radius",500))),100,10000);
        rtpMin=Math.clamp(getConfig().getInt("rtp-min-distance",80),32,rtpRadius-1);
        rtpDelay=Math.clamp(getConfig().getInt("rtp-cooldown-seconds",120),30,600);
        try{vault=new ClanVault(foundation.gameplayDatabase());vault.initialize().get(15,TimeUnit.SECONDS);}
        catch(Exception e){getLogger().error("Cannot initialize clan vault",e);vault=null;}
        active=true;
        getServer().getPluginManager().registerEvents(this,this);
        getServer().getScheduler().scheduleRepeatingTask(this,this::rtpTick,5);
        getServer().getScheduler().scheduleRepeatingTask(this,this::activityTick,100);
        warmNames();
        pvp.setAllyCheck((a,b)->{String x=clan(a);return x!=null&&x.equals(clan(b));});
        getLogger().info("NEXORA Grief 0.5 ready: named homes, clans, async RTP");
    }
    private boolean put(String k,String value){Map<String,String> m=new HashMap<>();m.put(k,value);return update(m);}
    private boolean update(Map<String,String> changes){
        Properties previous=new Properties();previous.putAll(data);
        changes.forEach((k,v)->{if(v==null)data.remove(k);else data.setProperty(k,v);});
        Path temp=file.resolveSibling(file.getFileName()+".tmp");
        try{
            try(Writer w=Files.newBufferedWriter(temp)){data.store(w,"NEXORA Grief");}
            try{Files.move(temp,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
            catch(AtomicMoveNotSupportedException e){Files.move(temp,file,StandardCopyOption.REPLACE_EXISTING);}
            return true;
        }catch(IOException e){data.clear();data.putAll(previous);getLogger().error("Cannot persist player state",e);return false;}
    }
    @Override public boolean onCommand(CommandSender sender,Command cmd,String label,String[] args){
        String n=cmd.getName();
        if(n.equals("grief")){sender.sendMessage("§dNEXORA GRIEF\n§f/kit — стартовый набор\n/home, /sethome, /delhome, /homes — именные дома\n/farm — заработок\n/combat, /pvprules — PvP\n/balance, /rank — профиль\n/pay — переводы; /clan, /cc — кланы; /rtp — случайная телепортация");return true;}
        if(!(sender instanceof Player p)){sender.sendMessage("Только игрок.");return true;}
        if(n.equals("clan"))return clanCommand(p,args);
        if(n.equals("cc"))return clanChat(p,args);
        if(n.equals("pay"))return pay(p,args);
        if(!p.isSurvival()||pvp.inCombat(p)||specialWorld(p.getLevel())&&!p.getLevel().getFolderName().equals("nexora_hub")){p.sendMessage("§cНедоступно в бою, специальном мире или вне выживания.");return true;}
        String id=p.getUniqueId().toString();
        switch(n){
            case "rtp" -> rtp(p);
            case "sethome" -> setHome(p,args);
            case "delhome" -> delHome(p,args);
            case "home" -> home(p,args);
            case "homes" -> homes(p,false);
            case "kit" -> {
                if(args.length==0){ui.open(p,"§5✦ NEXORA • КИТЫ",List.of(
                    new ChestUI.Button(20,272,"§aСтартовый",q->getServer().dispatchCommand(q,"kit start"),"§7Один раз"),
                    new ChestUI.Button(22,297,"§eЕжедневный",q->getServer().dispatchCommand(q,"kit daily"),"§7Раз в день"),
                    new ChestUI.Button(24,266,"§dНабор доната",q->getServer().dispatchCommand(q,"kit donor"),p.hasPermission("nexora.perk.kit")?"§aРаз в день":"§7Требуется привилегия"),
                    new ChestUI.Button(45,262,"§7Назад",q->getServer().dispatchCommand(q,"menu"))));break;}
                String kit=args.length==1?args[0].toLowerCase(Locale.ROOT):"";
                if(kit.equals("elite"))kit="donor";
                if(!Set.of("start","daily","donor").contains(kit)){p.sendMessage("§e/kit start | /kit daily | /kit donor");break;}
                boolean donor=kit.equals("donor"),daily=kit.equals("daily");
                if(donor&&!p.hasPermission("nexora.perk.kit")){p.sendMessage("§cНужна привилегия с доступом к донат-набору.");break;}
                String key=id+(donor?".donor":daily?".daily":".kit");String mark=donor||daily?day():"claimed";
                if(mark.equals(data.getProperty(key))){p.sendMessage("§eЭтот комплект уже получен.");break;}
                Item[] items=donor?new Item[]{Item.get(297,0,16),Item.get(17,0,32),Item.get(4,0,32),Item.get(265,0,4)}
                    :daily?new Item[]{Item.get(297,0,8),Item.get(17,0,16),Item.get(4,0,32)}
                    :new Item[]{Item.get(272),Item.get(274),Item.get(275),Item.get(297,0,food),Item.get(17,0,wood)};
                long free=p.getInventory().getContents().entrySet().stream().filter(e->e.getKey()<36&&!e.getValue().isNull()).count();
                if(free>36-items.length){p.sendMessage("§eОсвободите "+items.length+" ячеек инвентаря.");break;}
                if(!put(key,mark)){p.sendMessage("§cОшибка сохранения, набор не выдан.");break;}
                for(Item item:items)for(Item leftover:p.getInventory().addItem(item))p.getLevel().dropItem(p,leftover);
                p.sendMessage("§aНабор выдан!");
            }
            default -> {return false;}
        }
        return true;
    }

    private static String day(){return LocalDate.now(ZoneOffset.UTC).toString();}
    private static boolean specialWorld(Level level){
        String n=level.getFolderName().toLowerCase(Locale.ROOT);
        return n.equals("nexora_hub")||n.startsWith("nexora_dungeon")||n.startsWith("nexora_arena")||n.startsWith("nexora_event")||n.startsWith("nexora_trial");
    }
    private int homeLimit(Player p){int homes=foundation.gameplayRank(p.getUniqueId()).homes();return Math.clamp(homes,1,20);}
    private String homeName(String[] a,Player p,String usage){
        String name=a.length==0?"home":a.length==1?a[0].toLowerCase(Locale.ROOT):"";
        if(!HomeSlots.valid(name)){p.sendMessage("§e"+usage+" — латиница, цифры и _ (1–16).");return null;}
        return name;
    }
    private void setHome(Player p,String[] a){
        String name=homeName(a,p,"/sethome [имя]");if(name==null)return;
        if(pvp.protectedLocation(p)||specialWorld(p.getLevel())){p.sendMessage("§cДом должен быть в обычном мире вне спавна.");return;}
        UUID id=p.getUniqueId();List<String> names=HomeSlots.names(data,id);
        if(!names.contains(name)&&names.size()>=homeLimit(p)){p.sendMessage("§cЛимит домов: "+homeLimit(p)+". Удалите ненужный через /delhome.");return;}
        if(names.contains(name)&&!HomeSlots.usable(names,name,homeLimit(p))){p.sendMessage("§cЭтот дом заблокирован текущим лимитом привилегии.");return;}
        Location l=p.getLocation();
        String world=Base64.getUrlEncoder().encodeToString(l.getLevel().getFolderName().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        p.sendMessage(put(HomeSlots.key(id,name),world+","+l.x+","+l.y+","+l.z+","+l.yaw+","+l.pitch)?"§aДом "+name+" сохранён.":"§cНе удалось сохранить дом.");
    }
    private void delHome(Player p,String[] a){
        String name=homeName(a,p,"/delhome [имя]");if(name==null)return;
        String key=HomeSlots.key(p.getUniqueId(),name);
        if(!data.containsKey(key)){p.sendMessage("§eТакого дома нет.");return;}
        p.sendMessage(put(key,null)?"§aДом удалён.":"§cОшибка сохранения.");
    }
    private void home(Player p,String[] a){
        UUID id=p.getUniqueId();List<String> names=HomeSlots.names(data,id);
        if(a.length==1&&a[0].equalsIgnoreCase("list")){homes(p,true);return;}
        if(a.length==0&&!names.contains("home")){homes(p,false);return;}
        String name=homeName(a,p,"/home [имя]");if(name==null)return;
        if(!names.contains(name)){p.sendMessage("§eДом не найден. /homes");return;}
        if(!HomeSlots.usable(names,name,homeLimit(p))){p.sendMessage("§cДом сохранён, но заблокирован текущим лимитом привилегии.");return;}
        long now=System.currentTimeMillis();if(cooldown.getOrDefault(id,0L)>now){p.sendMessage("§eДом на перезарядке.");return;}
        try{
            String[] v=data.getProperty(HomeSlots.key(id,name)).split(",");
            String world=new String(Base64.getUrlDecoder().decode(v[0]),java.nio.charset.StandardCharsets.UTF_8);
            Level level=getServer().getLevelByName(world);if(level==null||specialWorld(level)){p.sendMessage("§cМир дома недоступен.");return;}
            Location target=new Location(Double.parseDouble(v[1]),Double.parseDouble(v[2]),Double.parseDouble(v[3]),Double.parseDouble(v[4]),Double.parseDouble(v[5]),level);
            if(!Double.isFinite(target.x)||!Double.isFinite(target.y)||!Double.isFinite(target.z))throw new IllegalArgumentException();
            if(p.teleport(level.getSafeSpawn(target),cn.nukkit.event.player.PlayerTeleportEvent.TeleportCause.PLUGIN)){cooldown.put(id,now+homeDelay*1000L);p.sendMessage("§aВы дома.");}else p.sendMessage("§cТелепортация отменена.");
        }catch(RuntimeException e){p.sendMessage("§cДом недоступен. Установите новый.");}
    }
    private void homes(Player p,boolean text){
        List<String> names=HomeSlots.names(data,p.getUniqueId());int limit=homeLimit(p);
        if(text){p.sendMessage("§dДома "+names.size()+"/"+limit+": "+(names.isEmpty()?"нет":names.toString()));p.sendMessage("§7/sethome [имя], /home [имя], /delhome [имя]");return;}
        List<ChestUI.Button> buttons=new ArrayList<>();int[] slots={10,11,12,13,14,15,16,19,20,21,22,23,24,25,28,29,30,31,32,33,34,37,38,39,40,41,42,43};
        buttons.add(new ChestUI.Button(4,339,"§dДома: "+names.size()+"/"+limit,null,"§7/sethome <имя> • сохранить","§7/delhome <имя> • удалить"));
        for(int i=0;i<Math.min(names.size(),slots.length);i++){
            String name=names.get(i);boolean allowed=i<limit;
            buttons.add(new ChestUI.Button(slots[i],allowed?355:166,(allowed?"§a":"§7")+name,
                    allowed?q->getServer().dispatchCommand(q,"home "+name):null,allowed?"§7Нажмите для телепорта":"§cНедоступно при текущей привилегии"));
        }
        if(names.isEmpty())buttons.add(new ChestUI.Button(22,340,"§7Нет домов",null,"§7/sethome [имя]"));
        buttons.add(new ChestUI.Button(45,262,"§7Назад",q->getServer().dispatchCommand(q,"menu")));
        ui.open(p,"§5✦ NEXORA • ДОМА",buttons);
    }
    @EventHandler public void onJoin(PlayerJoinEvent e){lastNames.put(e.getPlayer().getUniqueId(),e.getPlayer().getName());}
    @EventHandler public void onQuit(PlayerQuitEvent e){
        UUID id=e.getPlayer().getUniqueId();waiting.remove(id);activity.remove(id);invitations.remove(id);
    }
    private void warmNames(){
        List<UUID> members=new ArrayList<>();for(String key:data.stringPropertyNames())if(key.endsWith(".clan")){
            try{members.add(UUID.fromString(key.substring(0,key.length()-5)));}catch(IllegalArgumentException ignored){}
        }
        if(members.isEmpty())return;
        try{foundation.gameplayDatabase().execute(c->{Map<UUID,String> found=new HashMap<>();
            try(var q=c.prepareStatement("SELECT last_known_name FROM nx_players WHERE uuid=?")){
                for(UUID id:members){q.setString(1,id.toString());try(var r=q.executeQuery()){if(r.next())found.put(id,r.getString(1));}}
            }
            if(active)getServer().getScheduler().scheduleTask(this,()->found.forEach(lastNames::putIfAbsent));
        });}catch(RuntimeException ignored){}
    }
    private String clan(UUID uuid){return data.getProperty(uuid+".clan");}
    private boolean owner(UUID uuid,String clan){return uuid.toString().equals(data.getProperty("clan."+clan+".owner"));}
    private boolean deputy(UUID uuid,String clan){return "deputy".equals(data.getProperty(uuid+".clanrole"))&&clan.equals(clan(uuid));}
    private boolean officer(UUID uuid,String clan){return owner(uuid,clan)||deputy(uuid,clan);}
    private String title(String clan){return data.getProperty("clan."+clan+".name",clan);}
    private List<UUID> members(String clan){
        List<UUID> result=new ArrayList<>();
        for(String key:data.stringPropertyNames())if(key.endsWith(".clan")&&clan.equals(data.getProperty(key))){
            try{result.add(UUID.fromString(key.substring(0,key.length()-5)));}catch(IllegalArgumentException ignored){}
        }
        result.sort(Comparator.comparing((UUID id)->!owner(id,clan)).thenComparing(id->!deputy(id,clan)).thenComparing(id->name(id).toLowerCase(Locale.ROOT)));
        return result;
    }
    private String name(UUID id){return getServer().getPlayer(id).map(Player::getName).orElse(lastNames.getOrDefault(id,id.toString()));}
    private int size(String clan){return members(clan).size();}
    private int xp(String clan){try{return Math.clamp(Integer.parseInt(data.getProperty("clan."+clan+".xp","0")),0,1000000);}catch(NumberFormatException e){return 0;}}
    private int tier(String clan){int v=xp(clan);for(int i=CLAN_XP.length-1;i>=0;i--)if(v>=CLAN_XP[i])return i;return 0;}
    private int cap(String clan){return CLAN_CAP[tier(clan)];}
    private UUID generation(String clan){
        String key="clan."+clan+".uuid",v=data.getProperty(key);
        if(v!=null){try{return UUID.fromString(v);}catch(IllegalArgumentException ignored){return null;}}
        UUID id=UUID.randomUUID();return put(key,id.toString())?id:null;
    }
    private UUID member(String clan,String input){
        List<UUID> matches=members(clan).stream().filter(id->name(id).equalsIgnoreCase(input)||id.toString().equalsIgnoreCase(input)).toList();
        return matches.size()==1?matches.get(0):null;
    }
    private boolean combat(UUID id){return getServer().getPlayer(id).map(pvp::inCombat).orElse(false);}
    private String role(UUID id,String clan){return owner(id,clan)?"Лидер":deputy(id,clan)?"Заместитель":"Участник";}
    private int activeSeconds(UUID id){ActivityDay a=activity.get(id);return a!=null&&a.day.equals(day())?a.seconds:0;}
    private void activityTick(){
        String today=day();
        for(Player p:getServer().getOnlinePlayers().values()){
            UUID id=p.getUniqueId();String clan=clan(id);if(clan==null){activity.remove(id);continue;}
            ActivityDay before=activity.get(id);Location current=p.getLocation();int seconds=before!=null&&before.day.equals(today)?before.seconds:0;
            if(before!=null&&before.day.equals(today)&&before.last.getLevel()==p.getLevel()&&p.isSurvival()&&!specialWorld(p.getLevel())&&!pvp.protectedLocation(p)
                    &&current.distanceSquared(before.last)>1&&current.distanceSquared(before.last)<10000)seconds=Math.min(CONTRIBUTION_SECONDS,seconds+5);
            activity.put(id,new ActivityDay(today,current,seconds));
        }
        long now=System.currentTimeMillis();invitations.values().removeIf(i->i.until<now);cooldown.values().removeIf(v->v<now);rtpCooldown.values().removeIf(v->v<now);rtpRetry.values().removeIf(v->v<now);
    }
    private void roster(Player p,String current,boolean text){
        List<UUID> list=members(current);
        if(text){p.sendMessage("§d"+title(current)+" §f"+list.size()+"/"+cap(current));for(UUID id:list)p.sendMessage("§7"+role(id,current)+" §f"+name(id)+(getServer().getPlayer(id).isPresent()?" §a●":" §8○"));return;}
        List<ChestUI.Button> b=new ArrayList<>();int[] slots={10,11,12,13,14,15,16,19,20,21,22,23,24,25,28,29,30,31,32,33,34};
        for(int i=0;i<Math.min(slots.length,list.size());i++){UUID id=list.get(i);boolean online=getServer().getPlayer(id).isPresent();
            b.add(new ChestUI.Button(slots[i],online?397:339,(online?"§a":"§7")+name(id),null,"§7"+role(id,current),online?"§aОнлайн":"§8Оффлайн"));}
        b.add(new ChestUI.Button(45,262,"§7Назад",q->getServer().dispatchCommand(q,"clan")));
        ui.open(p,"§5✦ NEXORA • УЧАСТНИКИ",b);
    }
    private void clanMenu(Player p,String current){
        List<ChestUI.Button> b=new ArrayList<>();
        if(current==null){b.add(new ChestUI.Button(13,345,"§7Вы не в клане",null,"§7/clan create <имя>"));b.add(new ChestUI.Button(22,388,"§aПринять приглашение",q->getServer().dispatchCommand(q,"clan accept")));}
        else{
            b.add(new ChestUI.Button(4,345,"§d"+title(current),null,"§7"+role(p.getUniqueId(),current),"§7Уровень "+(tier(current)+1)+" • "+size(current)+"/"+cap(current)));
            b.add(new ChestUI.Button(20,397,"§bУчастники",q->getServer().dispatchCommand(q,"clan members")));
            b.add(new ChestUI.Button(22,388,"§6Казна",q->getServer().dispatchCommand(q,"clan treasury"),"§7/clan deposit <сумма>","§7/clan withdraw <сумма> (лидер)"));
            b.add(new ChestUI.Button(24,399,"§aРазвитие клана",q->getServer().dispatchCommand(q,"clan contribute"),"§fXP: "+xp(current),"§7Прогулка/игра вне спавна: "+activeSeconds(p.getUniqueId())+"/900 сек.","§7Нажми: ежедневный вклад +10 XP"));
            b.add(new ChestUI.Button(31,340,"§bУправление",null,"§7/clan invite <ник>","§7/clan promote/demote <ник>","§7/clan transfer <ник>","§7/clan kick <ник>"));
        }
        b.add(new ChestUI.Button(45,262,"§7Назад",q->getServer().dispatchCommand(q,"menu")));ui.open(p,"§5✦ NEXORA • КЛАНЫ",b);
    }
    private boolean clanCommand(Player p,String[] a){
        UUID id=p.getUniqueId();lastNames.put(id,p.getName());String current=clan(id);
        if(a.length==0){clanMenu(p,current);return true;}
        String sub=a[0].toLowerCase(Locale.ROOT);
        if(Set.of("create","invite","accept","leave","kick","promote","demote","transfer","contribute","deposit","withdraw").contains(sub)){
            if(!p.isSurvival()||pvp.inCombat(p)||specialWorld(p.getLevel())&&!p.getLevel().getFolderName().equals("nexora_hub")){p.sendMessage("§cНедоступно в бою или специальном мире.");return true;}
            if(current!=null&&vaultBusy.contains(current)){p.sendMessage("§eДождитесь операции казны.");return true;}
        }
        switch(sub){
            case "info" -> p.sendMessage(current==null?"§7Вы не в клане.":"§d"+title(current)+" §f• уровень "+(tier(current)+1)+" • "+xp(current)+" XP • "+size(current)+"/"+cap(current));
            case "members","list" -> {if(current==null)p.sendMessage("§7Вы не в клане.");else roster(p,current,a.length>1&&a[1].equals("text"));}
            case "create" -> {
                if(current!=null||a.length!=2||!a[1].matches("[A-Za-z0-9_]{3,16}")){p.sendMessage("§eНазвание: 3–16 латинских букв, цифр или _. Покиньте старый клан.");break;}
                String c=a[1].toLowerCase(Locale.ROOT);
                if(data.containsKey("clan."+c+".owner")){p.sendMessage("§cНазвание занято.");break;}
                Map<String,String> changes=new HashMap<>();changes.put(id+".clan",c);changes.put(id+".clanrole",null);changes.put("clan."+c+".owner",id.toString());changes.put("clan."+c+".name",a[1]);changes.put("clan."+c+".uuid",UUID.randomUUID().toString());changes.put("clan."+c+".xp","0");
                p.sendMessage(update(changes)?"§aКлан создан.":"§cОшибка сохранения.");
            }
            case "invite" -> {
                if(current==null||!officer(id,current)||a.length!=2){p.sendMessage("§cЛидер/заместитель: /clan invite <ник>");break;}
                Player target=getServer().getPlayerExact(a[1]);UUID g=generation(current);
                if(g==null||target==null||clan(target.getUniqueId())!=null||size(current)>=cap(current)){p.sendMessage("§cИгрок недоступен, уже в клане или клан заполнен.");break;}
                invitations.put(target.getUniqueId(),new Invite(current,g,id,System.currentTimeMillis()+60000));
                p.sendMessage("§aПриглашение отправлено.");target.sendMessage("§dКлан "+title(current)+" приглашает: /clan accept (60 сек.)");
            }
            case "accept" -> {
                Invite invite=invitations.remove(id);
                if(current!=null||invite==null||invite.until()<System.currentTimeMillis()||!data.containsKey("clan."+invite.clan()+".owner")||!invite.generation.equals(generation(invite.clan()))||!officer(invite.inviter,invite.clan())||size(invite.clan())>=cap(invite.clan())||vaultBusy.contains(invite.clan())){p.sendMessage("§cНет действующего приглашения.");break;}
                Map<String,String> changes=new HashMap<>();changes.put(id+".clan",invite.clan());changes.put(id+".clanrole",null);
                p.sendMessage(update(changes)?"§aВы вступили в клан.":"§cОшибка сохранения.");
            }
            case "leave" -> {
                if(current==null){p.sendMessage("§cВы не в клане.");break;}
                if(!owner(id,current)){
                    Map<String,String> c=new HashMap<>();c.put(id+".clan",null);c.put(id+".clanrole",null);p.sendMessage(update(c)?"§aВы покинули клан.":"§cОшибка сохранения.");break;
                }
                if(size(current)>1){p.sendMessage("§eПередайте лидерство: /clan transfer <ник>.");break;}
                if(a.length!=2||!a[1].equalsIgnoreCase("confirm")){p.sendMessage("§eУдаление пустого клана: /clan leave confirm (казна должна быть пуста).");break;}
                disband(p,current);
            }
            case "kick","promote","demote","transfer" -> {
                if(current==null||a.length!=2||(!sub.equals("kick")&&!owner(id,current))||(sub.equals("kick")&&!officer(id,current))){p.sendMessage("§e/clan "+sub+" <ник> (права руководства)");break;}
                UUID target=member(current,a[1]);
                if(target==null||target.equals(id)||owner(target,current)||combat(target)||(!owner(id,current)&&deputy(target,current))){p.sendMessage("§cУчастник не найден, защищён или находится в бою.");break;}
                Map<String,String> c=new HashMap<>();
                switch(sub){
                    case "kick"->{c.put(target+".clan",null);c.put(target+".clanrole",null);}
                    case "promote"->c.put(target+".clanrole","deputy");
                    case "demote"->c.put(target+".clanrole",null);
                    case "transfer"->{c.put("clan."+current+".owner",target.toString());c.put(target+".clanrole",null);c.put(id+".clanrole","deputy");}
                }
                if(update(c)){p.sendMessage("§aИзменение сохранено: "+name(target));getServer().getPlayer(target).ifPresent(q->q.sendMessage("§eРуководство клана изменило вашу роль/членство."));}else p.sendMessage("§cОшибка сохранения.");
            }
            case "contribute" -> {
                if(current==null){p.sendMessage("§cСначала вступите в клан.");break;}
                if(day().equals(data.getProperty(id+".clancontrib"))){p.sendMessage("§eВклад уже внесён сегодня.");break;}
                if(activeSeconds(id)<CONTRIBUTION_SECONDS){p.sendMessage("§eАктивная игра вне спавна: "+activeSeconds(id)+"/900 сек.");break;}
                int before=tier(current);
                if(update(Map.of(id+".clancontrib",day(),"clan."+current+".xp",Integer.toString(Math.min(1000000,xp(current)+10))))){
                    p.sendMessage("§a+10 XP клану. Уровень "+(tier(current)+1));
                    if(tier(current)>before)for(UUID m:members(current))getServer().getPlayer(m).ifPresent(q->q.sendMessage("§dКлан повысил уровень! Лимит: "+cap(current)));
                }else p.sendMessage("§cОшибка сохранения.");
            }
            case "treasury","deposit","withdraw" -> vaultCommand(p,current,sub,a);
            default -> p.sendMessage("§e/clan create | invite | accept | members | transfer | promote | demote | kick | leave | contribute | treasury | deposit | withdraw");
        }return true;
    }
    private void disband(Player p,String clan){
        UUID owner=p.getUniqueId(),g=generation(clan);
        if(vault==null||g==null||!vaultBusy.add(clan)){p.sendMessage("§cКазна недоступна.");return;}
        vault.balance(g).whenComplete((balance,error)->{if(active)getServer().getScheduler().scheduleTask(this,()->{
            vaultBusy.remove(clan);Player current=getServer().getPlayer(owner).orElse(null);
            if(error!=null||balance!=0){if(current!=null)current.sendMessage("§cКазна должна быть пуста. /clan withdraw <сумма>");return;}
            if(current==null||combat(owner)||!owner(owner,clan)||size(clan)!=1)return;
            Map<String,String> changes=new HashMap<>();changes.put(owner+".clan",null);changes.put(owner+".clanrole",null);
            for(String key:data.stringPropertyNames())if(key.startsWith("clan."+clan+"."))changes.put(key,null);
            if(update(changes)){invitations.values().removeIf(i->i.clan.equals(clan));current.sendMessage("§aКлан удалён.");}else current.sendMessage("§cОшибка сохранения.");
        });});
    }
    private void vaultCommand(Player p,String clan,String sub,String[] a){
        if(clan==null||vault==null){p.sendMessage("§cКазна недоступна.");return;}
        UUID id=p.getUniqueId(),g=generation(clan);if(g==null||!vaultBusy.add(clan)){p.sendMessage("§eОбработка предыдущей операции.");return;}
        CompletableFuture<Long> f;
        if(sub.equals("treasury"))f=vault.balance(g);
        else{
            long amount=0;try{if(a.length==2)amount=Long.parseLong(a[1]);}catch(NumberFormatException ignored){}
            if(amount<1||amount>ClanVault.LIMIT||sub.equals("withdraw")&&!owner(id,clan)){
                vaultBusy.remove(clan);p.sendMessage("§e/clan "+sub+" <сумма 1–1000000000>"+(sub.equals("withdraw")?" (только лидер)":""));return;
            }
            f=vault.move(UUID.randomUUID(),g,id,sub.equals("deposit")?amount:-amount);
        }
        f.whenComplete((balance,error)->{if(active)getServer().getScheduler().scheduleTask(this,()->{
            vaultBusy.remove(clan);getServer().getPlayer(id).ifPresent(q->{
                if(error!=null){q.sendMessage("§cОперация не выполнена: проверьте средства или повторите позже.");return;}
                q.sendMessage("§6Казна клана: "+balance+" монет.");
                foundation.refreshPlayerHud(q);
            });
        });});
    }
    private boolean clanChat(Player p,String[] a){
        String c=clan(p.getUniqueId());if(c==null||a.length==0){p.sendMessage("§e/cc <сообщение> — для членов клана.");return true;}
        String msg=String.join(" ",a);
        for(Player member:getServer().getOnlinePlayers().values())if(c.equals(clan(member.getUniqueId())))member.sendMessage("§d[Клан] §f"+p.getName()+": "+msg);
        return true;
    }
    private boolean pay(Player p,String[] a){
        if(a.length!=2){p.sendMessage("§e/pay <игрок> <сумма>");return true;}
        Player target=getServer().getPlayerExact(a[0]);long amount;
        try{amount=Long.parseLong(a[1]);}catch(NumberFormatException e){amount=0;}
        UUID from=p.getUniqueId();
        if(target==null||target.getUniqueId().equals(from)||amount<=0||amount>1000000000L||!transfers.add(from)){p.sendMessage("§cПроверьте игрока, сумму или дождитесь предыдущего перевода.");return true;}
        UUID to=target.getUniqueId();String name=target.getName();long value=amount;String source=p.getName();
        foundation.transferGameplayBalance(from,to,value).whenComplete((ok,error)->{
            if(!active)return;
            try{getServer().getScheduler().scheduleTask(this,()->{
                transfers.remove(from);
                getServer().getPlayer(from).ifPresent(player->player.sendMessage(error==null?"§aПереведено "+value+" монет: "+name:"§cПеревод не выполнен. Проверьте баланс."));
                if(error==null)getServer().getPlayer(to).ifPresent(player->player.sendMessage("§aПолучено "+value+" монет от "+source));
            });}catch(RuntimeException ignored){}
        });
        return true;
    }
    private void rtp(Player p){
        UUID id=p.getUniqueId();long now=System.currentTimeMillis();
        if(waiting.remove(id)!=null){p.sendMessage("§eПоиск RTP отменён.");return;}
        if(specialWorld(p.getLevel())&&!p.getLevel().getFolderName().equals("nexora_hub")){p.sendMessage("§cНельзя уйти из специального мира через RTP.");return;}
        if(rtpCooldown.getOrDefault(id,0L)>now||rtpRetry.getOrDefault(id,0L)>now){p.sendMessage("§e/rtp на перезарядке.");return;}
        if(waiting.size()>=3){p.sendMessage("§eПоиск занят. Повторите через несколько секунд.");return;}
        Level target=getServer().getDefaultLevel();
        if(target==null||specialWorld(target)){p.sendMessage("§cМир выживания недоступен.");return;}
        rtpRetry.put(id,now+15000);waiting.put(id,new RtpRequest(id,target,p.getLocation()));p.sendMessage("§bИщем безопасное место, не отходите и не вступайте в бой. /rtp — отмена.");
    }
    private boolean choose(RtpRequest r,long now){
        Position s=r.target.getSpawnLocation();var random=ThreadLocalRandom.current();
        for(int i=0;i<30;i++){
            int dx=random.nextInt(-rtpRadius,rtpRadius+1),dz=random.nextInt(-rtpRadius,rtpRadius+1);
            long dist=(long)dx*dx+(long)dz*dz;
            if(dist<(long)rtpMin*rtpMin||dist>(long)rtpRadius*rtpRadius)continue;
            int cx=(s.getFloorX()+dx)>>4,cz=(s.getFloorZ()+dz)>>4;
            if(!r.tried.add(Level.chunkHash(cx,cz)))continue;
            if(!r.target.isAsyncChunkLoadEnabled()&&!r.target.isChunkLoaded(cx,cz))continue;
            r.cx=cx;r.cz=cz;r.started=now;r.candidate=true;r.attempts++;return true;
        }return false;
    }
    private void rtpTick(){
        if(waiting.isEmpty())return;
        UUID id=waiting.keySet().iterator().next();RtpRequest r=waiting.remove(id);
        Player p=getServer().getPlayer(id).orElse(null);if(p==null)return;
        long now=System.currentTimeMillis();
        if(!p.isSurvival()||!p.isAlive()||pvp.inCombat(p)||p.getLevel()!=r.origin.getLevel()||p.distanceSquared(r.origin)>64
                ||r.target!=getServer().getDefaultLevel()||r.target.getProvider()==null){
            p.sendMessage("§eПоиск RTP отменён: перемещение, бой или смена мира.");return;
        }
        if(now>r.expires||r.attempts>=6&&!r.candidate){p.sendMessage("§eНе нашёл безопасное место. Попробуйте позже.");return;}
        try{
            if(!r.candidate&&!choose(r,now)){p.sendMessage("§eНет доступного безопасного района. Попробуйте позже.");return;}
            if(now-r.started>7500){r.candidate=false;waiting.put(id,r);return;}
            if(r.target.getChunkIfLoaded(r.cx,r.cz)==null){
                // Native engine async disk read; never force a synchronous load of unknown terrain.
                r.target.requestChunkLoadAsync(r.cx,r.cz);waiting.put(id,r);return;
            }
            // Native Nukkit async population/generation, with its built-in queue limit. Do not force.
            if(!r.target.populateChunk(r.cx,r.cz)){waiting.put(id,r);return;}
            Position s=r.target.getSpawnLocation();
            for(int i=0;i<16;i++){
                int x=(r.cx<<4)+ThreadLocalRandom.current().nextInt(1,15),z=(r.cz<<4)+ThreadLocalRandom.current().nextInt(1,15);
                long dx=x-s.getFloorX(),dz=z-s.getFloorZ(),dist=dx*dx+dz*dz;
                if(dist<(long)rtpMin*rtpMin||dist>(long)rtpRadius*rtpRadius)continue;
                int y=r.target.getHighestBlockAt(x,z,false);
                if(y<r.target.getMinBlockY()||y+2>r.target.getMaxBlockY())continue;
                Block base=r.target.getBlock(x,y,z);
                if(!Set.of(Block.GRASS,Block.DIRT,Block.STONE,Block.SAND,Block.GRAVEL,Block.SNOW_BLOCK).contains(base.getId())||!base.isSolid())continue;
                Position dest=new Position(x+0.5,y+1,z+0.5,r.target);
                if(!r.target.getBlock(x,y+1,z).isAir()||!r.target.getBlock(x,y+2,z).isAir()||pvp.protectedLocation(dest))continue;
                if(p.teleport(dest,cn.nukkit.event.player.PlayerTeleportEvent.TeleportCause.PLUGIN)){rtpCooldown.put(id,now+rtpDelay*1000L);p.sendMessage("§aВы в мире грифа.");}
                else p.sendMessage("§eТелепортация отменена.");
                return;
            }
            r.candidate=false;waiting.put(id,r);
        }catch(RuntimeException e){p.sendMessage("§cПоиск остановлен. Повторите позднее.");getLogger().warning("RTP: "+e.getMessage());}
    }
    @Override public void onDisable(){active=false;waiting.clear();vaultBusy.clear();if(pvp!=null)pvp.setAllyCheck((a,b)->false);}
}
