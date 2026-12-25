package ru.nexora.gameplay.admin;
import cn.nukkit.Player;
import cn.nukkit.command.*;
import cn.nukkit.event.*;
import cn.nukkit.event.player.*;
import ru.nexora.gameplay.ui.ChestUI;
import cn.nukkit.plugin.PluginBase;
import ru.nexora.nukkit.NexoraPlugin;
import ru.nexora.nukkit.commands.*;
import java.util.*;
import java.nio.file.*;
import java.io.*;

public final class AdminPlugin extends PluginBase implements Listener {
 private final Properties mutes=new Properties();private Path file;private NexoraPlugin core;
 private ChestUI ui;
 @Override public void onEnable(){
  core=(NexoraPlugin)getServer().getPluginManager().getPlugin("NEXORA");ui=(ChestUI)getServer().getPluginManager().getPlugin("NEXORA_UI");saveDefaultConfig();file=getDataFolder().toPath().resolve("mutes.properties");
  try{if(Files.exists(file))try(Reader r=Files.newBufferedReader(file)){mutes.load(r);}}catch(IOException e){getLogger().error("Cannot read mutes",e);getServer().getPluginManager().disablePlugin(this);return;}
  getServer().getPluginManager().registerEvents(this,this);
 }
 private boolean mute(UUID id,Long until){
  String key=id.toString(),old=(String)mutes.get(key);if(until==null)mutes.remove(key);else mutes.setProperty(key,until.toString());Path tmp=file.resolveSibling("mutes.tmp");
  try{try(Writer w=Files.newBufferedWriter(tmp)){mutes.store(w,"NEXORA moderation");}try{Files.move(tmp,file,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);}catch(AtomicMoveNotSupportedException e){Files.move(tmp,file,StandardCopyOption.REPLACE_EXISTING);}return true;}
  catch(IOException e){if(old==null)mutes.remove(key);else mutes.setProperty(key,old);return false;}
 }
 @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
 public void chat(PlayerChatEvent e){if(muted(e.getPlayer())){e.setCancelled(true);e.getPlayer().sendMessage("§cЧат временно заблокирован.");}}
 @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
 public void commands(PlayerCommandPreprocessEvent e){
  String c=e.getMessage().strip().toLowerCase(Locale.ROOT).split("\\s+",2)[0].replaceFirst("^/","");if(c.contains(":"))c=c.substring(c.lastIndexOf(':')+1);
  if(muted(e.getPlayer())&&Set.of("cc","msg","tell","w","r","reply","me","say").contains(c)){e.setCancelled(true);e.getPlayer().sendMessage("§cЧат временно заблокирован.");}
 }
 private boolean muted(Player p){try{return Long.parseLong(mutes.getProperty(p.getUniqueId().toString(),"0"))>System.currentTimeMillis();}catch(NumberFormatException e){return false;}}
 @Override public boolean onCommand(CommandSender s,Command c,String label,String[] a){
  if(!s.hasPermission("nexora.gameplay.admin"))return true;
  if(a.length==0){
   if(s instanceof Player p){ui.open(p,"§c✦ NEXORA • АДМИН",List.of(
       new ChestUI.Button(13,339,"§fОнлайн: "+getServer().getOnlinePlayers().size(),q->getServer().dispatchCommand(q,"nadmin online")),
       new ChestUI.Button(20,296,"§aФермерский ивент",q->getServer().dispatchCommand(q,"eventadmin farm")),
       new ChestUI.Button(22,276,"§cPvP ивент",q->getServer().dispatchCommand(q,"eventadmin pvp")),
       new ChestUI.Button(24,166,"§cОстановить ивент",q->getServer().dispatchCommand(q,"eventadmin stop")),
       new ChestUI.Button(31,340,"§eКоманды управления",this::help),
       new ChestUI.Button(40,54,"§6Журнал торговли",q->getServer().dispatchCommand(q,"tradeadmin"))));}else help(s);return true;
  }
  switch(a[0]){
   case "online" -> s.sendMessage("§fОнлайн: "+getServer().getOnlinePlayers().values().stream().map(Player::getName).toList());
   case "setspawn" -> {
    if(!(s instanceof Player p)){s.sendMessage("Только из игры.");break;}var l=p.getLocation();
    if(l.getLevel()!=getServer().getDefaultLevel()){s.sendMessage("§cСпавн задаётся в главном мире.");break;}
    try{new SpawnStorage(core.getDataFolder().toPath()).save(new SpawnData(l.getLevel().getFolderName(),l.x,l.y,l.z,(float)l.yaw,(float)l.pitch));l.getLevel().setSpawnLocation(l);s.sendMessage("§aСпавн ядра и NEXORA сохранён.");}
    catch(IOException e){getLogger().error("Spawn write failed",e);s.sendMessage("§cОшибка сохранения.");}
   }
   case "kick","mute","unmute" -> {
    if(a.length<2){help(s);break;}Player target=getServer().getPlayerExact(a[1]);
    if(target==null||target.hasPermission("nexora.gameplay.admin")){s.sendMessage("§cИгрок недоступен или защищён.");break;}
    if(a[0].equals("kick")){target.kick(a.length>2?String.join(" ",Arrays.copyOfRange(a,2,a.length)):"Кик администратора NEXORA");getLogger().info(s.getName()+" kicked "+target.getName());break;}
    Long until=null;
    if(a[0].equals("mute")){try{long minutes=Long.parseLong(a[2]);if(minutes<1||minutes>10080)throw new IllegalArgumentException();until=System.currentTimeMillis()+minutes*60000;}
      catch(RuntimeException e){s.sendMessage("§e/nadmin mute <ник> <1–10080 минут>");break;}}
    if(mute(target.getUniqueId(),until)){s.sendMessage("§aГотово.");target.sendMessage(until==null?"§aЧат разблокирован.":"§cЧат заблокирован.");getLogger().info(s.getName()+" "+a[0]+" "+target.getName());}else s.sendMessage("§cОшибка сохранения.");
   }
   default -> help(s);
  }return true;
 }
 private void help(CommandSender s){s.sendMessage("§d/nadmin online | setspawn | kick <ник> [причина] | mute <ник> <мин> | unmute <ник>\n§7/eventadmin — ивенты; /tradeadmin — журнал торговли; /setrank — привилегии.");}
}
