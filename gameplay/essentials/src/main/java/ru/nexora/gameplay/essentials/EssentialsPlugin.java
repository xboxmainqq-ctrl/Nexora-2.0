package ru.nexora.gameplay.essentials;

import cn.nukkit.Player;
import cn.nukkit.block.Block;
import cn.nukkit.block.BlockID;
import cn.nukkit.inventory.AnvilInventory;
import cn.nukkit.network.protocol.ContainerClosePacket;
import cn.nukkit.network.protocol.UpdateBlockPacket;
import cn.nukkit.network.protocol.types.inventory.ContainerType;
import cn.nukkit.level.GlobalBlockPalette;
import ru.nexora.nukkit.NexoraPlugin;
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
 private static final long REPAIR_DELAY=12*60*60*1000L;
 private record Portable(Position pos,boolean anvil,AnvilInventory window,long deadline,boolean opened){}
 private final Map<UUID,Portable> portable=new HashMap<>();
 private final Map<UUID,Long> stationCooldown=new HashMap<>();
 @Override public void onEnable(){
  saveDefaultConfig();ui=(ChestUI)getServer().getPluginManager().getPlugin("NEXORA_UI");pvp=(PvpPlugin)getServer().getPluginManager().getPlugin("NEXORA_PvP");
  tpTimeout=Math.clamp(getConfig().getInt("tpa-timeout-seconds",60),15,180);tpDelay=Math.clamp(getConfig().getInt("teleport-cooldown-seconds",15),5,90);reportDelay=Math.clamp(getConfig().getInt("report-cooldown-seconds",60),10,300);
  file=getDataFolder().toPath().resolve("essentials.properties");
  try{if(Files.exists(file))try(Reader r=Files.newBufferedReader(file)){data.load(r);}}catch(IOException e){getLogger().error("Cannot read essentials",e);getServer().getPluginManager().disablePlugin(this);return;}
  getServer().getPluginManager().registerEvents(this,this);
  getServer().getScheduler().scheduleRepeatingTask(this,this::checkPortable,10);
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
 @EventHandler public void quit(PlayerQuitEvent e){UUID id=e.getPlayer().getUniqueId();recordTime(id,System.currentTimeMillis());save();joins.remove(id);previous.remove(id);portable.remove(id);stationCooldown.remove(id);requests.remove(id);requests.values().removeIf(r->r.from().equals(id));}
 @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true)
 public void teleport(PlayerTeleportEvent e){
  if(e.getCause()==PlayerTeleportEvent.TeleportCause.ENDER_PEARL||e.getCause()==PlayerTeleportEvent.TeleportCause.CHORUS_FRUIT)return;
  closePortable(e.getPlayer(),true);
  previous.put(e.getPlayer().getUniqueId(),e.getFrom().getLocation());
 }
 @EventHandler public void death(PlayerDeathEvent e){previous.remove(e.getEntity().getUniqueId());closePortable(e.getEntity(),false);}
 private boolean canTeleport(Player p){if(pvp.inCombat(p)||!p.isOnline()||cooldown.getOrDefault(p.getUniqueId(),0L)>System.currentTimeMillis()){p.sendMessage("§cТелепорт недоступен: бой или перезарядка.");return false;}return true;}
 private void tp(Player p,Position pos){if(canTeleport(p)&&pos!=null&&pos.getLevel()!=null&&p.teleport(pos,PlayerTeleportEvent.TeleportCause.PLUGIN)){cooldown.put(p.getUniqueId(),System.currentTimeMillis()+tpDelay*1000L);p.sendMessage("§aТелепортация выполнена.");}}
 private String encode(Location l){return Base64.getUrlEncoder().encodeToString(l.getLevel().getFolderName().getBytes(java.nio.charset.StandardCharsets.UTF_8))+","+l.x+","+l.y+","+l.z+","+l.yaw+","+l.pitch;}
 private Location decode(String v){try{String[] a=v.split(",");Level l=getServer().getLevelByName(new String(Base64.getUrlDecoder().decode(a[0]),java.nio.charset.StandardCharsets.UTF_8));if(l==null)return null;
  double x=Double.parseDouble(a[1]),y=Double.parseDouble(a[2]),z=Double.parseDouble(a[3]);if(!Double.isFinite(x)||!Double.isFinite(y)||!Double.isFinite(z))return null;return new Location(x,y,z,Double.parseDouble(a[4]),Double.parseDouble(a[5]),l);}catch(RuntimeException e){return null;}}
 private List<String> warps(){return data.stringPropertyNames().stream().filter(k->k.startsWith("warp.")).map(k->k.substring(5)).sorted().toList();}
 private boolean safePerk(Player p,String permission){
  if(!p.hasPermission(permission)){p.sendMessage("§cЭта способность недоступна с вашей привилегией.");return false;}
  if(!p.isSurvival()||pvp.inCombat(p)||Set.of("nexora_dungeon","nexora_event_arena").contains(p.getLevel().getFolderName())){
   p.sendMessage("§cСпособность недоступна в бою, испытании или вне выживания.");return false;}
  return true;
 }
 private long repairReady(UUID id){try{return Long.parseLong(data.getProperty("repair.ready."+id,"0"));}catch(NumberFormatException e){return Long.MAX_VALUE;}}
 private void repair(Player p){
  if(!safePerk(p,"nexora.perk.repair"))return;UUID id=p.getUniqueId();long now=System.currentTimeMillis(),ready=repairReady(id);
  if(ready>now){p.sendMessage("§eСледующий ремонт через "+((ready-now+59999)/60000)+" мин.");return;}
  Item held=p.getInventory().getItemInHand();
  if(held.isNull()||held.getCount()!=1||held.getMaxDurability()<=0||held.getDamage()<=0){
   p.sendMessage("§eВозьми один повреждённый инструмент или предмет брони в руку.");return;}
  Item fixed=held.clone();fixed.setDamage(0);
  // Persist the cooldown first; crash or failure is conservative, not repeatable free repairs.
  if(!change("repair.ready."+id,Long.toString(now+REPAIR_DELAY))){p.sendMessage("§cНе удалось сохранить перезарядку.");return;}
  if(p.getInventory().setItemInHand(fixed)){p.save(false);p.sendMessage("§aПредмет отремонтирован. §7Перезарядка 12 часов.");}
  else {getLogger().warning("Repair inventory write failed for "+id);p.sendMessage("§cРемонт не завершён, обратитесь к администратору.");}
 }
 private void sendStation(Player p,Position pos,int id,int meta){
  if(!p.isOnline()||p.getLevel()!=pos.getLevel())return;
  UpdateBlockPacket pkt=new UpdateBlockPacket();pkt.x=pos.getFloorX();pkt.y=pos.getFloorY();pkt.z=pos.getFloorZ();pkt.flags=UpdateBlockPacket.FLAG_ALL_PRIORITY;
  pkt.blockRuntimeId=GlobalBlockPalette.getOrCreateRuntimeId(p.protocol,id,meta);p.dataPacket(pkt);
 }
 private void restoreStation(Player p,Position pos){
  if(!p.isOnline()||p.getLevel()!=pos.getLevel())return;
  Block b=pos.getLevel().getBlock(pos);
  sendStation(p,pos,b.getId(),b.getDamage());
 }
 private boolean foreignInventory(Player p){return p.formOpen||p.getTopWindow().filter(inv->inv!=p.getCraftingGrid()).isPresent();}
 private void openPortable(Player p,boolean anvil){
  String perm=anvil?"nexora.perk.anvil":"nexora.perk.workbench";
  if(!safePerk(p,perm))return;
  if(ui.hasOpenOrPending(p)){ui.close(p);getServer().getScheduler().scheduleDelayedTask(this,()->{if(p.isOnline()&&!ui.hasOpenOrPending(p))openPortable(p,anvil);},10);return;}
  UUID id=p.getUniqueId();long now=System.currentTimeMillis();
  if(portable.containsKey(id)||foreignInventory(p)||p.craftingType!=Player.CRAFTING_SMALL||stationCooldown.getOrDefault(id,0L)>now){
   p.sendMessage("§eЗакрой открытый интерфейс и повтори команду.");return;}
  Level l=p.getLevel();Position pos=null;
  for(int dy=2;dy<=4;dy++){
   int y=p.getFloorY()+dy;if(y>=l.getDimensionData().getMaxHeight())continue;
   if(l.getBlock(p.getFloorX(),y,p.getFloorZ()).isAir()){pos=new Position(p.getFloorX(),y,p.getFloorZ(),l);break;}
  }
  if(pos==null){p.sendMessage("§eДля интерфейса нужно свободное место над игроком.");return;}
  stationCooldown.put(id,now+1500);
  Portable pending=new Portable(pos,anvil,null,now+300000,false);portable.put(id,pending);
  try{sendStation(p,pos,anvil?BlockID.ANVIL:BlockID.WORKBENCH,0);}catch(RuntimeException error){portable.remove(id);getLogger().warning("Portable station failed: "+error);return;}
  getServer().getScheduler().scheduleDelayedTask(this,()->{
   if(portable.get(id)!=pending)return;
   if(!p.isOnline()||p.getLevel()!=pending.pos().getLevel()||p.distanceSquared(pending.pos())>36||foreignInventory(p)||
      p.craftingType!=Player.CRAFTING_SMALL||!safePerk(p,perm)){closePortable(p,false);return;}
   if(anvil){
    if(p.getWindowById(Player.ANVIL_WINDOW_ID)!=null){closePortable(p,false);return;}
    AnvilInventory inv=new AnvilInventory(p.getUIInventory(),pending.pos());
    if(p.addWindow(inv,Player.ANVIL_WINDOW_ID)<0){closePortable(p,false);return;}
    portable.put(id,new Portable(pending.pos(),true,inv,pending.deadline(),true));
   }else{
    // Use the ordinary server crafting implementation; only the station block is client-side.
    Block table=Block.get(BlockID.WORKBENCH,0,pending.pos());
    table.onActivate(Item.get(0),p);
    if(p.craftingType!=Player.CRAFTING_BIG){closePortable(p,false);return;}
    portable.put(id,new Portable(pending.pos(),false,null,pending.deadline(),true));
   }
  },5);
 }
 private void closePortable(Player p,boolean forced){
  Portable session=portable.remove(p.getUniqueId());if(session==null)return;
  if(forced&&session.opened()){
   if(session.anvil()&&p.getWindowById(Player.ANVIL_WINDOW_ID)==session.window())p.removeWindow(session.window());
   else if(!session.anvil()&&p.craftingType==Player.CRAFTING_BIG){
    p.craftingType=Player.CRAFTING_SMALL;p.resetCraftingGridType();
    if(p.isOnline()){ContainerClosePacket close=new ContainerClosePacket();close.windowId=-1;
     close.type=ContainerType.from(1);close.wasServerInitiated=true;p.dataPacket(close);}
   }
  }
  restoreStation(p,session.pos());
 }
 private void checkPortable(){
  long now=System.currentTimeMillis();stationCooldown.values().removeIf(t->t<=now);
  for(UUID id:List.copyOf(portable.keySet())){
   Player p=getServer().getPlayer(id).orElse(null);if(p==null){portable.remove(id);continue;}
   Portable state=portable.get(id);if(state==null)continue;
   if(pvp.inCombat(p)||!p.isSurvival()||p.getLevel()!=state.pos().getLevel()||p.distanceSquared(state.pos())>36||now>=state.deadline()||
       !p.hasPermission(state.anvil()?"nexora.perk.anvil":"nexora.perk.workbench"))closePortable(p,true);
   else if(state.opened()&&(state.anvil()?p.getWindowById(Player.ANVIL_WINDOW_ID)!=state.window():p.craftingType!=Player.CRAFTING_BIG))closePortable(p,false);
  }
 }
 private ChestUI.Button perk(Player p,int slot,int icon,String title,String node,String command,String details){
  boolean allowed=p.hasPermission(node);
  return new ChestUI.Button(slot,icon,(allowed?"§a":"§7")+title,allowed?q->getServer().dispatchCommand(q,command):null,
       allowed?"§aДоступно":"§cНе разблокировано",details);
 }
 private void perks(Player p){
  var core=(NexoraPlugin)getServer().getPluginManager().getPlugin("NEXORA");var rank=core.gameplayRank(p.getUniqueId());
  ui.open(p,"§5✦ NEXORA • СПОСОБНОСТИ",List.of(
    new ChestUI.Button(4,339,"§d"+rank.displayName(),null,"§7Дома: "+(rank.administrative()?"по настройкам сервера":rank.homes()),"§7Улучшения действуют с привилегией"),
    perk(p,10,298,"Шапка","nexora.perk.hat","hat","§7VIP и выше"),
    perk(p,12,297,"Восстановить голод","nexora.perk.feed","feed","§7PREMIUM и выше"),
    perk(p,14,58,"Верстак","nexora.perk.workbench","workbench","§7HERO и выше"),
    perk(p,16,130,"Эндер-сундук","nexora.perk.enderchest","ec","§7ELITE и выше"),
    perk(p,22,145,"Наковальня","nexora.perk.anvil","anvil","§7OVERLORD и выше"),
    perk(p,24,54,"Набор","nexora.perk.kit","kit donor","§7LEGEND и выше"),
    perk(p,31,278,"Ремонт","nexora.perk.repair","repair","§7PHANTOM и выше • 12 часов"),
    new ChestUI.Button(45,262,"§7Назад",q->getServer().dispatchCommand(q,"menu"))));
 }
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
   case "perks" -> perks(p);
   case "repair" -> repair(p);
   case "workbench","anvil" -> openPortable(p,cmd.equals("anvil"));
   case "hat" -> {
    if(!safePerk(p,"nexora.perk.hat"))break;
    Item hand=p.getInventory().getItemInHand(),head=p.getInventory().getHelmet();if(hand.isNull()||hand.getCount()!=1||!head.isNull()){p.sendMessage("§eОсвободите слот шлема и возьмите один предмет.");break;}
    if(p.getInventory().setItemInHand(Item.get(0))){if(p.getInventory().setHelmet(hand))p.sendMessage("§aГотово.");else p.getInventory().setItemInHand(hand);}
   }
   case "ec" -> {
    if(!safePerk(p,"nexora.perk.enderchest"))break;
    if(ui.hasOpenOrPending(p)){
     ui.close(p);getServer().getScheduler().scheduleDelayedTask(this,()->{
      if(p.isOnline()&&!ui.hasOpenOrPending(p)&&!foreignInventory(p)&&safePerk(p,"nexora.perk.enderchest"))
       p.addWindow(p.getEnderChestInventory());
     },10);break;
    }
    if(foreignInventory(p)){p.sendMessage("§eЗакройте другой интерфейс.");break;}
    p.addWindow(p.getEnderChestInventory());
   }
   default -> {return false;}
  }return true;
 }
 @Override public void onDisable(){for(Player p:getServer().getOnlinePlayers().values())closePortable(p,true);for(UUID id:List.copyOf(joins.keySet()))recordTime(id,System.currentTimeMillis());save();}
}
