package ru.nexora.gameplay.essentials;

import cn.nukkit.Player;
import cn.nukkit.command.*;
import cn.nukkit.event.*;
import cn.nukkit.event.player.*;
import cn.nukkit.level.*;
import cn.nukkit.item.Item;
import cn.nukkit.plugin.PluginBase;
import ru.nexora.gameplay.pvp.PvpPlugin;
import ru.nexora.gameplay.ui.ChestUI;
import java.util.*;
import java.nio.file.*;
import java.io.*;

public final class EssentialsPlugin extends PluginBase implements Listener {
 private record Request(UUID from,long expires){}
 private final Map<UUID,Request> requests=new HashMap<>();
 private final Map<UUID,Location> previous=new HashMap<>();
 private final Map<UUID,Long> cooldown=new HashMap<>(),reportCooldown=new HashMap<>(),joins=new HashMap<>();
 private final Properties data=new Properties();private Path file;private ChestUI ui;private PvpPlugin pvp;
 private int tpTimeout,tpDelay,reportDelay;
 @Override public void onEnable(){
  saveDefaultConfig();ui=(ChestUI)getServer().getPluginManager().getPlugin("NEXORA_UI");pvp=(PvpPlugin)getServer().getPluginManager().getPlugin("NEXORA_PvP");
  tpTimeout=Math.clamp(getConfig().getInt("tpa-timeout-seconds",60),15,180);tpDelay=Math.clamp(getConfig().getInt("teleport-cooldown-seconds",15),5,90);reportDelay=Math.clamp(getConfig().getInt("report-cooldown-seconds",60),10,300);
  file=getDataFolder().toPath().resolve("essentials.properties");
  try{if(Files.exists(file))try(Reader r=Files.newBufferedReader(file)){data.load(r);}}catch(IOException e){getLogger().error("Cannot read essentials",e);getServer().getPluginManager().disablePlugin(this);return;}
  getServer().getPluginManager().registerEvents(this,this);
  getServer().getScheduler().scheduleRepeatingTask(this,()->{
   long now=System.currentTimeMillis();requests.values().removeIf(t->t.expires()<now);cooldown.values().removeIf(t->t<now);reportCooldown.values().removeIf(t->t<now);
   for(Player p:getServer().getOnlinePlayers().values())recordTime(p.getUniqueId(),now);
   save();
  },1200);
 }
 private boolean save(){
  Path tmp=file.resolveSibling(file.getFileName()+".tmp");
  try{try(Writer w=Files.newBufferedWriter(tmp)){data.store(w,"NEXORA essentials");}try{Files.move(tmp,file,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);}catch(AtomicMoveNotSupportedException e){Files.move(tmp,file,StandardCopyOption.REPLACE_EXISTING);}return true;}
  catch(IOException e){getLogger().error("Save failed",e);return false;}
 }
 private boolean change(String key,String value){String old=(String)data.get(key);if(value==null)data.remove(key);else data.setProperty(key,value);if(save())return true;if(old==null)data.remove(key);else data.setProperty(key,old);return false;}
 private long millis(UUID id){try{return Long.parseLong(data.getProperty("time."+id,"0"));}catch(NumberFormatException e){return 0;}}
 private void recordTime(UUID id,long now){long old=joins.getOrDefault(id,now);data.setProperty("time."+id,Long.toString(millis(id)+Math.max(0,now-old)));joins.put(id,now);}
 @EventHandler public void join(PlayerJoinEvent e){joins.put(e.getPlayer().getUniqueId(),System.currentTimeMillis());}
 @EventHandler public void quit(PlayerQuitEvent e){UUID id=e.getPlayer().getUniqueId();recordTime(id,System.currentTimeMillis());save();joins.remove(id);previous.remove(id);requests.remove(id);requests.values().removeIf(r->r.from().equals(id));}
 @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true)
 public void teleport(PlayerTeleportEvent e){
  if(e.getCause()==PlayerTeleportEvent.TeleportCause.ENDER_PEARL||e.getCause()==PlayerTeleportEvent.TeleportCause.CHORUS_FRUIT)return;
  previous.put(e.getPlayer().getUniqueId(),e.getFrom().getLocation());
 }
 @EventHandler public void death(PlayerDeathEvent e){previous.remove(e.getEntity().getUniqueId());}
 private boolean canTeleport(Player p){if(pvp.inCombat(p)||!p.isOnline()||cooldown.getOrDefault(p.getUniqueId(),0L)>System.currentTimeMillis()){p.sendMessage("§cТелепорт недоступен: бой или перезарядка.");return false;}return true;}
 private void tp(Player p,Position pos){if(canTeleport(p)&&pos!=null&&pos.getLevel()!=null&&p.teleport(pos,PlayerTeleportEvent.TeleportCause.PLUGIN)){cooldown.put(p.getUniqueId(),System.currentTimeMillis()+tpDelay*1000L);p.sendMessage("§aТелепортация выполнена.");}}
 private String encode(Location l){return Base64.getUrlEncoder().encodeToString(l.getLevel().getFolderName().getBytes(java.nio.charset.StandardCharsets.UTF_8))+","+l.x+","+l.y+","+l.z+","+l.yaw+","+l.pitch;}
 private Location decode(String v){try{String[] a=v.split(",");Level l=getServer().getLevelByName(new String(Base64.getUrlDecoder().decode(a[0]),java.nio.charset.StandardCharsets.UTF_8));if(l==null)return null;
  double x=Double.parseDouble(a[1]),y=Double.parseDouble(a[2]),z=Double.parseDouble(a[3]);if(!Double.isFinite(x)||!Double.isFinite(y)||!Double.isFinite(z))return null;return new Location(x,y,z,Double.parseDouble(a[4]),Double.parseDouble(a[5]),l);}catch(RuntimeException e){return null;}}
 private List<String> warps(){return data.stringPropertyNames().stream().filter(k->k.startsWith("warp.")).map(k->k.substring(5)).sorted().toList();}
 @Override public boolean onCommand(CommandSender s,Command c,String label,String[] a){
  if(!(s instanceof Player p)){s.sendMessage("Только из игры.");return true;}UUID id=p.getUniqueId();String cmd=c.getName();
  switch(cmd){
   case "tptoggle" -> {
    String key="tpa.disabled."+id;
    boolean disable=!data.containsKey(key);
    if(!change(key,disable?"true":null)){p.sendMessage("§cНе удалось сохранить настройку.");break;}
    if(disable)requests.remove(id);
    p.sendMessage("§5§lNEX§d§lORA §r§8» §fЗапросы телепортации: "+(disable?"§cвыключены":"§aвключены"));
   }
   case "tpa" -> {
    if(a.length!=1||!canTeleport(p)){p.sendMessage("§e/tpa <ник>");break;}Player target=getServer().getPlayerExact(a[0]);
    if(target==null||target.getUniqueId().equals(id)||pvp.inCombat(target)){p.sendMessage("§cИгрок недоступен.");break;}
    if(data.containsKey("tpa.disabled."+target.getUniqueId())){p.sendMessage("§eИгрок отключил запросы телепортации.");break;}
    Request old=requests.get(target.getUniqueId());if(old!=null&&old.expires()>System.currentTimeMillis()){p.sendMessage("§eУ игрока уже есть запрос.");break;}
    requests.put(target.getUniqueId(),new Request(id,System.currentTimeMillis()+tpTimeout*1000L));p.sendMessage("§aЗапрос отправлен.");target.sendMessage("§b"+p.getName()+" хочет к вам: /tpaccept или /tpdeny");
   }
   case "tpaccept" -> {
    Request r=requests.remove(id);if(r==null||r.expires()<System.currentTimeMillis()||pvp.inCombat(p)){p.sendMessage("§cНет доступного запроса.");break;}
    Player from=getServer().getPlayer(r.from()).orElse(null);if(from==null){p.sendMessage("§cИгрок вышел.");break;}tp(from,p.getLocation());
   }
   case "tpdeny" -> {Request r=requests.remove(id);if(r!=null)getServer().getPlayer(r.from()).ifPresent(q->q.sendMessage("§eЗапрос отклонён."));p.sendMessage("§eЗапрос отклонён.");}
   case "setwarp","delwarp" -> {
    if(!p.hasPermission("nexora.essentials.warp")||a.length!=1||!a[0].matches("[A-Za-z0-9_-]{1,24}")){p.sendMessage("§cНужны права и корректное имя.");break;}
    String key="warp."+a[0].toLowerCase(Locale.ROOT);
    if(cmd.equals("setwarp")&&!data.containsKey(key)&&warps().size()>=35){p.sendMessage("§cЛимит варпов 35.");break;}
    p.sendMessage(change(key,cmd.equals("setwarp")?encode(p.getLocation()):null)?"§aВарп обновлён.":"§cОшибка сохранения.");
   }
   case "warp","warps" -> {
    if(a.length==1){String n=a[0].toLowerCase(Locale.ROOT);Location dest=decode(data.getProperty("warp."+n,""));if(dest==null)p.sendMessage("§cВарп не найден.");else tp(p,dest);break;}
    List<ChestUI.Button> buttons=new ArrayList<>();int slot=10;
    for(String n:warps()){if(slot%9==8)slot+=2;if(slot>=44)break;buttons.add(new ChestUI.Button(slot++,339,"§a"+n,q->getServer().dispatchCommand(q,"warp "+n)));}
    if(buttons.isEmpty())buttons.add(new ChestUI.Button(22,339,"§eВарпы пока не созданы",null));
    buttons.add(new ChestUI.Button(45,262,"§7Назад",q->getServer().dispatchCommand(q,"menu")));ui.open(p,"§5✦ NEXORA • ВАРПЫ",buttons);
   }
   case "back" -> {Location pos=previous.get(id);if(pos==null)p.sendMessage("§eНет предыдущей точки.");else tp(p,pos);}
   case "playtime" -> {long t=millis(id)+Math.max(0,System.currentTimeMillis()-joins.getOrDefault(id,System.currentTimeMillis()));p.sendMessage("§dNEXORA §fИгровое время: §6"+t/3600000+" ч "+(t/60000%60)+" мин");}
   case "report" -> {
    long now=System.currentTimeMillis();if(a.length<2||reportCooldown.getOrDefault(id,0L)>now){p.sendMessage("§e/report <ник> <причина> либо подождите.");break;}
    String text=String.join(" ",Arrays.copyOfRange(a,1,a.length)).replaceAll("[\\r\\n]"," ");if(text.length()>200)text=text.substring(0,200);String report=p.getName()+" → "+a[0]+": "+text;
    getLogger().info("REPORT "+report);for(Player staff:getServer().getOnlinePlayers().values())if(staff.hasPermission("nexora.staff.reports")||staff.isOp())staff.sendMessage("§c[Жалоба] §f"+report);
    reportCooldown.put(id,now+reportDelay*1000L);p.sendMessage("§aЖалоба передана в журнал и онлайн-модераторам.");
   }
   case "hat" -> {
    if(!p.hasPermission("nexora.perk.hat")||pvp.inCombat(p)||!p.isSurvival())break;
    Item hand=p.getInventory().getItemInHand(),head=p.getInventory().getHelmet();if(hand.isNull()||hand.getCount()!=1||!head.isNull()){p.sendMessage("§eОсвободите слот шлема и возьмите один предмет.");break;}
    if(p.getInventory().setItemInHand(Item.get(0))){if(p.getInventory().setHelmet(hand))p.sendMessage("§aГотово.");else p.getInventory().setItemInHand(hand);}
   }
   case "ec" -> {
    if(pvp.inCombat(p)||!p.hasPermission("nexora.perk.enderchest")){p.sendMessage("§cЭндер-сундук недоступен.");break;}
    p.addWindow(p.getEnderChestInventory());
   }
   default -> {return false;}
  }return true;
 }
 @Override public void onDisable(){for(UUID id:List.copyOf(joins.keySet()))recordTime(id,System.currentTimeMillis());save();}
}
