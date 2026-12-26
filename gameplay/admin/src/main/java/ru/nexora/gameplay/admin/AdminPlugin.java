package ru.nexora.gameplay.admin;

import cn.nukkit.Player;
import cn.nukkit.command.*;
import cn.nukkit.event.*;
import cn.nukkit.event.player.*;
import cn.nukkit.plugin.PluginBase;
import ru.nexora.gameplay.ui.ChestUI;
import ru.nexora.nukkit.NexoraPlugin;
import ru.nexora.nukkit.commands.*;
import ru.nexora.players.model.RankDefinition;
import ru.nexora.players.storage.PlayerRepository;
import ru.nexora.players.storage.RankRepository;
import java.util.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.nio.file.*;
import java.io.*;

public final class AdminPlugin extends PluginBase implements Listener {
 private ModerationStore moderation;
 private NexoraPlugin core;
 private PlayerRepository profiles;private RankRepository ranks;
 private ChestUI ui;
 private final Set<String> pending=new HashSet<>();
 private static final String FULL="nexora.gameplay.admin";
 private static final String MUTE="nexora.staff.mute", KICK="nexora.staff.kick", BAN="nexora.staff.ban.temp", REPORTS="nexora.staff.reports", MANAGE="nexora.staff.manage";
 private static final DateTimeFormatter DATE=DateTimeFormatter.ofPattern("dd.MM HH:mm 'UTC'").withZone(ZoneOffset.UTC);
 @Override public void onEnable(){
  core=(NexoraPlugin)getServer().getPluginManager().getPlugin("NEXORA");
  ui=(ChestUI)getServer().getPluginManager().getPlugin("NEXORA_UI");
  profiles=new PlayerRepository(core.gameplayDatabase());ranks=new RankRepository(core.gameplayDatabase());saveDefaultConfig();
  Path folder=getDataFolder().toPath();
  try{moderation=new ModerationStore(folder.resolve("moderation.properties"),folder.resolve("mutes.properties"));moderation.purge(System.currentTimeMillis());}
  catch(IOException e){getLogger().error("Cannot read moderation state; plugin disabled, do not overwrite data",e);getServer().getPluginManager().disablePlugin(this);return;}
  getServer().getPluginManager().registerEvents(this,this);
  getServer().getScheduler().scheduleRepeatingTask(this,()->{
   try{moderation.purge(System.currentTimeMillis());}catch(IOException e){getLogger().error("Could not prune expired sanctions",e);}
  },1200);
  getLogger().info("NEXORA moderation ready: UUID time-limited restrictions and durable audit");
 }
 private boolean full(CommandSender s){return s.hasPermission(FULL);}
 private boolean allowed(CommandSender s,String permission){return full(s)||s.hasPermission(permission);}
 private boolean staff(CommandSender s){return full(s)||s.hasPermission(MUTE)||s.hasPermission(KICK)||s.hasPermission(BAN)||s.hasPermission(REPORTS)||s.hasPermission(MANAGE);}
 private boolean canHistory(CommandSender s){return allowed(s,REPORTS)||allowed(s,MANAGE);}
 private boolean check(CommandSender s,String permission){if(allowed(s,permission))return true;s.sendMessage("§cНедостаточно прав.");return false;}
 private boolean muted(Player p){return moderation.active("mute",p.getUniqueId(),System.currentTimeMillis())!=null;}
 private String safe(String value,int max){
  value=value.replaceAll("§.","").replaceAll("[\\p{Cntrl}]"," ").strip();
  return value.length()>max?value.substring(0,max):value;
 }
 @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
 public void login(PlayerLoginEvent e){
  var ban=moderation.active("ban",e.getPlayer().getUniqueId(),System.currentTimeMillis());
  if(ban==null)return;
  e.setKickMessage("§cВременная блокировка до "+DATE.format(Instant.ofEpochMilli(ban.until()))+". Причина: "+ban.reason());
  e.setCancelled(true);
 }
 @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
 public void chat(PlayerChatEvent e){if(muted(e.getPlayer())){e.setCancelled(true);e.getPlayer().sendMessage("§cЧат временно заблокирован.");}}
 @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
 public void commands(PlayerCommandPreprocessEvent e){
  String c=e.getMessage().strip().toLowerCase(Locale.ROOT).split("\\s+",2)[0].replaceFirst("^/","");if(c.contains(":"))c=c.substring(c.lastIndexOf(':')+1);
  if(muted(e.getPlayer())&&Set.of("cc","msg","tell","w","r","reply","me","say","whisper","broadcast","bc").contains(c)){e.setCancelled(true);e.getPlayer().sendMessage("§cЧат временно заблокирован.");}
 }
 @Override public boolean onCommand(CommandSender s,Command c,String label,String[] a){
  if(!staff(s)){s.sendMessage("§cНедостаточно прав.");return true;}
  if(a.length==0){
   if(s instanceof Player p){
    List<ChestUI.Button> buttons=new ArrayList<>();
    buttons.add(new ChestUI.Button(13,339,"§fОнлайн: "+getServer().getOnlinePlayers().size(),q->getServer().dispatchCommand(q,"nadmin online")));
    buttons.add(new ChestUI.Button(31,340,"§eКоманды управления",this::help));
    if(canHistory(s))buttons.add(new ChestUI.Button(39,340,"§dЖурнал наказаний",q->getServer().dispatchCommand(q,"nadmin punishments")));
    if(s.hasPermission("nexora.events.admin")) {
      buttons.add(new ChestUI.Button(20,296,"§aФермерский ивент",q->getServer().dispatchCommand(q,"eventadmin farm")));
      buttons.add(new ChestUI.Button(22,276,"§cPvP ивент",q->getServer().dispatchCommand(q,"eventadmin pvp")));
      buttons.add(new ChestUI.Button(24,166,"§cОстановить ивент",q->getServer().dispatchCommand(q,"eventadmin stop")));
    }
    if(s.hasPermission("nexora.trade.admin"))buttons.add(new ChestUI.Button(40,54,"§6Журнал торговли",q->getServer().dispatchCommand(q,"tradeadmin")));
    ui.open(p,"§c✦ NEXORA • АДМИН",buttons);
   }else help(s);return true;
  }
  switch(a[0].toLowerCase(Locale.ROOT)){
   case "online" -> s.sendMessage("§fОнлайн: "+getServer().getOnlinePlayers().values().stream().map(Player::getName).toList());
   case "setspawn" -> {
    if(!check(s,FULL))break;
    if(!(s instanceof Player p)){s.sendMessage("Только из игры.");break;}var l=p.getLocation();
    if(l.getLevel()!=getServer().getDefaultLevel()){s.sendMessage("§cСпавн задаётся в главном мире.");break;}
    try{new SpawnStorage(core.getDataFolder().toPath()).save(new SpawnData(l.getLevel().getFolderName(),l.x,l.y,l.z,(float)l.yaw,(float)l.pitch));l.getLevel().setSpawnLocation(l);s.sendMessage("§aСпавн ядра и NEXORA сохранён.");}
    catch(IOException e){getLogger().error("Spawn write failed",e);s.sendMessage("§cОшибка сохранения.");}
   }
   case "punishments" -> {
    if(!canHistory(s)){s.sendMessage("§cНет доступа к журналу.");break;}
    String filter=null;int page=1;
    try{
       if(a.length>3)throw new IllegalArgumentException();
       if(a.length==2){if(a[1].matches("[0-9]+"))page=Integer.parseInt(a[1]);else filter=a[1];}
       if(a.length==3){filter=a[1];page=Integer.parseInt(a[2]);}
       if(page<1||page>1000)throw new IllegalArgumentException();
       history(s,filter,page);
    }catch(RuntimeException e){s.sendMessage("§e/nadmin punishments [ник] [страница]");}
   }
   case "kick","mute","unmute","tempban","unban" -> punish(s,a);
   default -> help(s);
  }return true;
 }
 private void history(CommandSender sender,String filter,int page){
    var rows=moderation.history(filter,page,10);
    sender.sendMessage("§dNEXORA §7| §fЖурнал наказаний §7["+page+"]"+(filter==null?"":" "+safe(filter,40)));
    if(rows.isEmpty()){sender.sendMessage("§7Записей нет.");return;}
    for(var row:rows){
        String until=row.until()>0?" до "+DATE.format(Instant.ofEpochMilli(row.until())):"";
        sender.sendMessage("§7#"+row.sequence()+" "+DATE.format(Instant.ofEpochMilli(row.at()))+
                " §f"+row.name()+" §e"+row.action()+"§7"+until+" §f"+row.actor()+" §7— "+row.reason());
    }
 }
 private String permission(String action){return switch(action){case "kick"->KICK;case "mute","unmute"->MUTE;default->BAN;};}
 private boolean protectedTarget(UUID uuid,String name){
   if(getServer().isOp(name))return true;
   Player p=getServer().getPlayer(uuid).orElse(null);
   return p!=null&&(p.isOp()||staff(p)||core.gameplayRank(uuid).administrative());
 }
 private void punish(CommandSender sender,String[] args){
  String action=args[0].toLowerCase(Locale.ROOT),perm=permission(action);
  if(!check(sender,perm))return;
  boolean timed=action.equals("mute")||action.equals("tempban"),creating=timed||action.equals("kick");
  if(args.length<2||(timed&&args.length<3)){help(sender);return;}
  String name=args[1];if(name.isBlank()||name.length()>64){sender.sendMessage("§cПроверьте ник.");return;}
  if(sender instanceof Player p&&p.getName().equalsIgnoreCase(name)){sender.sendMessage("§cНельзя применить команду к себе.");return;}
  long minutes=0;
  if(timed)try{
      minutes=Long.parseLong(args[2]);
      if(minutes<1||minutes>10080)throw new IllegalArgumentException();
  }catch(RuntimeException e){sender.sendMessage("§e/nadmin "+action+" <ник> <1–10080 минут> [причина]");return;}
  int start=timed?3:2;
  final String reason=safe(args.length>start?String.join(" ",Arrays.copyOfRange(args,start,args.length)):"Без уточнения",160);
  final long length=minutes;
  Player target=getServer().getPlayerExact(name);
  if(action.equals("kick")&&target==null){sender.sendMessage("§cКик доступен для игрока онлайн.");return;}
  UUID id=target!=null?target.getUniqueId():getServer().lookupName(name).orElse(null);
  if(id==null){sender.sendMessage("§cТакой игрок ещё не известен серверу.");return;}
  if(sender instanceof Player p&&p.getUniqueId().equals(id)){sender.sendMessage("§cНельзя применить команду к себе.");return;}
  if(creating&&protectedTarget(id,name)){sender.sendMessage("§cИгрок защищён как сотрудник или оператор.");return;}
  // Serialize changes to one player; resolve profile + rank in DB instead of trusting an old nickname/cache.
  String key=id.toString();if(!pending.add(key)){sender.sendMessage("§eДождитесь предыдущей операции.");return;}
  profiles.find(id).thenCombine(ranks.find(id),(profile,rank)->new AbstractMap.SimpleImmutableEntry<>(profile,rank)).whenComplete((result,error)->{
   if(!isEnabled())return;
   try{getServer().getScheduler().scheduleTask(this,()->{
    pending.remove(key);if(!isEnabled()||(sender instanceof Player p&&!p.isOnline()))return;
    if(!allowed(sender,perm)){sender.sendMessage("§cПрава изменились.");return;}
    if(error!=null){getLogger().error("Moderation identity/rank lookup failed",error);sender.sendMessage("§cНе удалось проверить игрока. Повторите позже.");return;}
    var profile=result.getKey();var rank=result.getValue();
    if(profile.isEmpty()||!profile.get().lastKnownName().equalsIgnoreCase(name)){
      sender.sendMessage("§cНик не совпадает с текущим профилем; наказание не выдано.");return;
    }
    if(creating&&(protectedTarget(id,name)||rank.map(r->RankDefinition.get(r.rankKey()).administrative()).orElse(false))){
      sender.sendMessage("§cИгрок защищён как сотрудник или оператор.");return;
    }
    Player online=getServer().getPlayer(id).orElse(null);
    if(online!=null&&!online.getName().equalsIgnoreCase(name)){sender.sendMessage("§cНик игрока изменился.");return;}
    executePunishment(sender,action,id,profile.get().lastKnownName(),online,length,reason);
   });}catch(RuntimeException e){if(isEnabled())getLogger().error("Could not schedule moderation action",e);}
  });
 }
 private void executePunishment(CommandSender sender,String action,UUID id,String name,Player target,long minutes,String reason){
   long now=System.currentTimeMillis(),until=minutes>0?now+minutes*60_000L:0;
   String actor=safe(sender.getName(),64);
   if(action.equals("unmute")&&moderation.active("mute",id,now)==null||action.equals("unban")&&moderation.active("ban",id,now)==null){
       sender.sendMessage("§7Активного ограничения нет.");return;
   }
   if(action.equals("kick")){
     if(target==null||!target.isOnline()){sender.sendMessage("§cИгрок вышел.");return;}
     if(!target.kick(PlayerKickEvent.Reason.KICKED_BY_ADMIN,reason)){sender.sendMessage("§eКик отменён другим плагином.");return;}
   }
   try{moderation.record(action,id,safe(name,64),actor,now,until,reason);}
   catch(IOException | RuntimeException e){
     getLogger().error("Moderation write failed ("+action+")",e);
     sender.sendMessage(action.equals("kick")?"§cКик выполнен, но журнал не записан; см. консоль.":"§cОшибка сохранения; ограничение не изменено.");return;
   }
   getLogger().info("MODERATION "+actor+" "+action+" "+safe(name,64)+" until="+until);
   sender.sendMessage("§a"+action+" — "+name+(until>0?" до "+DATE.format(Instant.ofEpochMilli(until)):"")+". Записано в журнал.");
   if(target==null)return;
   switch(action){
     case "mute" -> target.sendMessage("§cЧат заблокирован до "+DATE.format(Instant.ofEpochMilli(until))+". "+reason);
     case "unmute" -> target.sendMessage("§aЧат разблокирован.");
     case "tempban" -> {
       if(!target.kick(PlayerKickEvent.Reason.KICKED_BY_ADMIN,"Временная блокировка до "+DATE.format(Instant.ofEpochMilli(until))+". "+reason))
           sender.sendMessage("§eБлокировка сохранена, но немедленный кик отменён.");
     }
   }
 }
 @Override public void onDisable(){pending.clear();}
 private void help(CommandSender s){
    s.sendMessage("§d/nadmin online");
    if(full(s))s.sendMessage("§7/nadmin setspawn");
    if(allowed(s,KICK))s.sendMessage("§7/nadmin kick <ник> [причина]");
    if(allowed(s,MUTE))s.sendMessage("§7/nadmin mute <ник> <мин> [причина] | unmute <ник>");
    if(allowed(s,BAN))s.sendMessage("§7/nadmin tempban <ник> <мин> [причина] | unban <ник>");
    if(canHistory(s))s.sendMessage("§7/nadmin punishments [ник] [страница]");
 }
}
