package ru.nexora.gameplay.survival;
import cn.nukkit.Player;
import cn.nukkit.block.Block;
import ru.nexora.nukkit.NexoraPlugin;
import ru.nexora.gameplay.ui.ChestUI;
import cn.nukkit.command.*;
import cn.nukkit.item.Item;
import cn.nukkit.level.*;
import cn.nukkit.plugin.PluginBase;
import ru.nexora.gameplay.pvp.PvpPlugin;
import java.util.*;
import java.nio.file.*;
import java.io.*;

public final class GriefPlugin extends PluginBase {
    private PvpPlugin pvp;
    private ChestUI ui;
    private NexoraPlugin foundation;
    private volatile boolean active;
    private final Map<UUID,Invite> invitations=new HashMap<>();
    private record Invite(String clan,long until){}
    private final Map<UUID,Long> rtpCooldown=new HashMap<>();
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
        active=true;
        pvp.setAllyCheck((a,b)->{String x=clan(a);return x!=null&&x.equals(clan(b));});
        getLogger().info("NEXORA Grief ready");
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
        if(n.equals("grief")){sender.sendMessage("§dNEXORA GRIEF\n§f/kit — стартовый набор\n/home, /sethome, /delhome — одна домашняя точка\n/farm — заработок\n/combat, /pvprules — PvP\n/balance, /rank — профиль\n/pay — переводы; /clan, /cc — кланы; /rtp — случайная телепортация");return true;}
        if(!(sender instanceof Player p)){sender.sendMessage("Только игрок.");return true;}
        if(n.equals("clan"))return clanCommand(p,args);
        if(n.equals("cc"))return clanChat(p,args);
        if(n.equals("pay"))return pay(p,args);
        if(!p.isSurvival()||pvp.inCombat(p)){p.sendMessage("§cНедоступно в бою или вне выживания.");return true;}
        String id=p.getUniqueId().toString();
        switch(n){
            case "rtp" -> rtp(p);
            case "sethome" -> {
                if(pvp.protectedLocation(p)){p.sendMessage("§cДом должен быть вне спавна.");break;}
                Location l=p.getLocation();
                String world=Base64.getUrlEncoder().encodeToString(l.getLevel().getFolderName().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                p.sendMessage(put(id+".home",world+","+l.x+","+l.y+","+l.z+","+l.yaw+","+l.pitch)?"§aДом сохранён.":"§cНе удалось сохранить дом.");
            }
            case "delhome" -> p.sendMessage(put(id+".home",null)?"§aДом удалён.":"§cОшибка сохранения.");
            case "home" -> {
                long now=System.currentTimeMillis();if(cooldown.getOrDefault(p.getUniqueId(),0L)>now){p.sendMessage("§eДом на перезарядке.");break;}
                String home=data.getProperty(id+".home");if(home==null){p.sendMessage("§eСначала /sethome.");break;}
                try{
                    String[] a=home.split(",");String world=new String(Base64.getUrlDecoder().decode(a[0]),java.nio.charset.StandardCharsets.UTF_8);
                    Level level=getServer().getLevelByName(world);if(level==null){p.sendMessage("§cМир дома не загружен.");break;}
                    Location target=new Location(Double.parseDouble(a[1]),Double.parseDouble(a[2]),Double.parseDouble(a[3]),Double.parseDouble(a[4]),Double.parseDouble(a[5]),level);
                    if(!Double.isFinite(target.x)||!Double.isFinite(target.y)||!Double.isFinite(target.z))throw new IllegalArgumentException();
                    if(p.teleport(level.getSafeSpawn(target),cn.nukkit.event.player.PlayerTeleportEvent.TeleportCause.PLUGIN)){cooldown.put(p.getUniqueId(),now+homeDelay*1000L);p.sendMessage("§aВы дома.");}else p.sendMessage("§cТелепортация отменена.");
                }catch(RuntimeException e){p.sendMessage("§cДом недоступен. Установите новый.");}
            }
            case "kit" -> {
                if(args.length==0){ui.open(p,"§5✦ NEXORA • КИТЫ",List.of(
                    new ChestUI.Button(21,272,"§aСтартовый",q->getServer().dispatchCommand(q,"kit start"),"§7Один раз"),
                    new ChestUI.Button(23,297,"§eЕжедневный",q->getServer().dispatchCommand(q,"kit daily"),"§7Раз в день"),
                    new ChestUI.Button(45,262,"§7Назад",q->getServer().dispatchCommand(q,"menu"))));break;}
                boolean daily=args.length==1&&args[0].equalsIgnoreCase("daily");
                if(args.length>1||(args.length==1&&!daily&&!args[0].equalsIgnoreCase("start"))){p.sendMessage("§e/kit start | /kit daily");break;}
                String key=id+(daily?".daily":".kit");String mark=daily?java.time.LocalDate.now(java.time.ZoneOffset.UTC).toString():"claimed";
                if(mark.equals(data.getProperty(key))){p.sendMessage("§eЭтот комплект уже получен.");break;}
                Item[] items=daily?new Item[]{Item.get(297,0,8),Item.get(17,0,16),Item.get(4,0,32)}
                    :new Item[]{Item.get(272),Item.get(274),Item.get(275),Item.get(297,0,food),Item.get(17,0,wood)};
                long free=p.getInventory().getContents().entrySet().stream().filter(e->e.getKey()<36&&!e.getValue().isNull()).count();
                if(free>36-items.length){p.sendMessage("§eОсвободите 5 ячеек инвентаря.");break;}
                if(!put(key,mark)){p.sendMessage("§cОшибка сохранения, набор не выдан.");break;}
                for(Item item:items)for(Item leftover:p.getInventory().addItem(item))p.getLevel().dropItem(p,leftover);
                p.sendMessage(daily?"§aЕжедневный набор выдан!":"§aСтартовый набор выдан!");
            }
            default -> {return false;}
        }
        return true;
    }

    private String clan(UUID uuid){return data.getProperty(uuid+".clan");}
    private boolean owner(UUID uuid,String clan){return uuid.toString().equals(data.getProperty("clan."+clan+".owner"));}
    private String title(String clan){return data.getProperty("clan."+clan+".name",clan);}
    private long size(String clan){return data.stringPropertyNames().stream().filter(k->k.endsWith(".clan")&&clan.equals(data.getProperty(k))).count();}
    private boolean clanCommand(Player p,String[] a){
        if(a.length==0){
            String clan=clan(p.getUniqueId());
            ui.open(p,"§dNEXORA • КЛАНЫ",List.of(
                new ChestUI.Button(13,345,clan==null?"§7Вы не в клане":"§d"+title(clan),null,clan==null?"§7Создайте свой или примите приглашение":"§7Участников: "+size(clan)),
                new ChestUI.Button(20,339,"§aСоздать",null,"§7/clan create <имя>"),
                new ChestUI.Button(22,388,"§aПринять приглашение",q->getServer().dispatchCommand(q,"clan accept"),"§7Вступить в клан"),
                new ChestUI.Button(24,340,"§bУправление",null,"§7/clan invite <ник>","§7/clan kick <ник>","§7/clan leave","§7/cc <текст>"),
                new ChestUI.Button(45,262,"§7Назад",q->getServer().dispatchCommand(q,"menu"))));return true;}
        UUID id=p.getUniqueId();String current=clan(id);
        switch(a[0].toLowerCase(Locale.ROOT)){
            case "info" -> p.sendMessage(current==null?"§7Вы не в клане.":"§dКлан "+title(current)+" §f• "+size(current)+" участник(ов)");
            case "create" -> {
                if(pvp.inCombat(p)){p.sendMessage("§cНельзя менять клан в бою.");break;}
                if(current!=null||a.length!=2||!a[1].matches("[A-Za-z0-9_]{3,16}")){p.sendMessage("§eНазвание: 3–16 латинских букв, цифр или _. Покиньте старый клан.");break;}
                String c=a[1].toLowerCase(Locale.ROOT);
                if(data.containsKey("clan."+c+".owner")){p.sendMessage("§cНазвание занято.");break;}
                p.sendMessage(update(Map.of(id+".clan",c,"clan."+c+".owner",id.toString(),"clan."+c+".name",a[1]))?"§aКлан создан.":"§cОшибка сохранения.");
            }
            case "invite" -> {
                if(current==null||!owner(id,current)||a.length!=2){p.sendMessage("§cТолько лидер: /clan invite <ник>");break;}
                Player target=getServer().getPlayerExact(a[1]);if(target==null||clan(target.getUniqueId())!=null||size(current)>=8){p.sendMessage("§cИгрок недоступен, уже в клане или клан заполнен.");break;}
                invitations.put(target.getUniqueId(),new Invite(current,System.currentTimeMillis()+60000));
                p.sendMessage("§aПриглашение отправлено.");target.sendMessage("§dКлан "+title(current)+" приглашает вас: /clan accept (60 сек.)");
            }
            case "accept" -> {
                if(pvp.inCombat(p)){p.sendMessage("§cНельзя менять клан в бою.");break;}
                Invite invite=invitations.remove(id);
                if(current!=null||invite==null||invite.until()<System.currentTimeMillis()||!data.containsKey("clan."+invite.clan()+".owner")||size(invite.clan())>=8){p.sendMessage("§cНет действующего приглашения.");break;}
                p.sendMessage(put(id+".clan",invite.clan())?"§aВы вступили в клан.":"§cОшибка сохранения.");
            }
            case "leave" -> {
                if(current==null){p.sendMessage("§cВы не в клане.");break;}
                if(pvp.inCombat(p)){p.sendMessage("§cНельзя менять клан в бою.");break;}
                Map<String,String> changes=new HashMap<>();changes.put(id+".clan",null);
                if(owner(id,current)){
                    if(size(current)>1){p.sendMessage("§eСначала исключите остальных участников.");break;}
                    changes.put("clan."+current+".owner",null);changes.put("clan."+current+".name",null);
                    invitations.values().removeIf(i->i.clan().equals(current));
                }
                p.sendMessage(update(changes)?"§aВы покинули клан.":"§cОшибка сохранения.");
            }
            case "kick" -> {
                if(current==null||!owner(id,current)||a.length!=2){p.sendMessage("§cТолько лидер: /clan kick <ник> (онлайн)");break;}
                Player target=getServer().getPlayerExact(a[1]);
                if(target==null||target==p||!current.equals(clan(target.getUniqueId()))||pvp.inCombat(p)||pvp.inCombat(target)){p.sendMessage("§cИгрок не может быть исключён сейчас.");break;}
                if(put(target.getUniqueId()+".clan",null)){p.sendMessage("§aУчастник исключён.");target.sendMessage("§eВы исключены из клана.");}else p.sendMessage("§cОшибка сохранения.");
            }
            default -> p.sendMessage("§e/clan create | invite | accept | leave | info | kick");
        }
        return true;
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
        long now=System.currentTimeMillis();UUID id=p.getUniqueId();
        if(rtpCooldown.getOrDefault(id,0L)>now){p.sendMessage("§e/rtp на перезарядке.");return;}
        Level level=getServer().getDefaultLevel();if(level==null){p.sendMessage("§cМир не загружен.");return;}
        Position spawn=level.getSpawnLocation();int radius=Math.clamp(getConfig().getInt("rtp-radius",500),100,1500),min=Math.clamp(getConfig().getInt("rtp-min-distance",80),32,radius-1);
        var random=java.util.concurrent.ThreadLocalRandom.current();
        for(int i=0;i<80;i++){
            int dx=random.nextInt(-radius,radius+1),dz=random.nextInt(-radius,radius+1);
            if(dx*dx+dz*dz<min*min)continue;
            int x=spawn.getFloorX()+dx,z=spawn.getFloorZ()+dz;
            if(!level.isChunkLoaded(x>>4,z>>4))continue; // never generate chunks on server thread
            int y=level.getHighestBlockAt(x,z);
            Block base=level.getBlock(x,y,z);
            if(!Set.of(Block.GRASS,Block.DIRT,Block.STONE,Block.SAND,Block.GRAVEL,Block.SNOW_BLOCK).contains(base.getId()))continue;
            Position dest=new Position(x+0.5,y+1,z+0.5,level);
            if(!base.isSolid()||!level.getBlock(x,y+1,z).isAir()||!level.getBlock(x,y+2,z).isAir()||pvp.protectedLocation(dest))continue;
            if(p.teleport(dest,cn.nukkit.event.player.PlayerTeleportEvent.TeleportCause.PLUGIN)){rtpCooldown.put(id,now+Math.clamp(getConfig().getInt("rtp-cooldown-seconds",120),30,600)*1000L);p.sendMessage("§aВы в мире грифа.");return;}
        }
        p.sendMessage("§eНе нашёл безопасное место среди загруженных чанков. Отойдите от спавна или повторите позже.");
    }
    @Override public void onDisable(){active=false;if(pvp!=null)pvp.setAllyCheck((a,b)->false);}
}
