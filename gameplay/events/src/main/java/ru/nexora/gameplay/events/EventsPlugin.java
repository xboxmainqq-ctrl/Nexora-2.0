package ru.nexora.gameplay.events;
import cn.nukkit.Player;
import cn.nukkit.block.*;
import cn.nukkit.command.*;
import cn.nukkit.entity.Entity;
import cn.nukkit.entity.projectile.EntityProjectile;
import cn.nukkit.event.*;
import cn.nukkit.event.block.BlockBreakEvent;
import cn.nukkit.event.entity.EntityDamageByEntityEvent;
import cn.nukkit.event.player.PlayerDeathEvent;
import cn.nukkit.plugin.PluginBase;
import ru.nexora.nukkit.NexoraPlugin;
import ru.nexora.gameplay.ui.ChestUI;
import java.util.*;

public final class EventsPlugin extends PluginBase implements Listener {
 private record Score(String name,int points){}
 private final Map<UUID,Score> scores=new HashMap<>();
 private final Map<UUID,Set<UUID>> opponents=new HashMap<>();
 private NexoraPlugin core;private ChestUI ui;private String mode="";private long end,next;private UUID eventId;
 private int duration,interval,min,prize;private boolean auto,turn;
 @Override public void onEnable(){
  core=(NexoraPlugin)getServer().getPluginManager().getPlugin("NEXORA");ui=(ChestUI)getServer().getPluginManager().getPlugin("NEXORA_UI");saveDefaultConfig();
  duration=Math.clamp(getConfig().getInt("duration-seconds",300),60,1800);
  interval=Math.clamp(getConfig().getInt("interval-minutes",30),5,240);
  min=Math.clamp(getConfig().getInt("min-players",2),1,100);prize=Math.clamp(getConfig().getInt("winner-coins",150),1,10000);
  auto=getConfig().getBoolean("auto-start",true);next=System.currentTimeMillis()+interval*60000L;
  getServer().getPluginManager().registerEvents(this,this);getServer().getScheduler().scheduleRepeatingTask(this,this::tick,20);
 }
 private void tick(){
  long now=System.currentTimeMillis();if(!mode.isEmpty()&&now>=end){finish();return;}
  if(mode.isEmpty()&&auto&&now>=next&&getServer().getOnlinePlayers().size()>=min){turn=!turn;start(turn?"farm":"pvp");}
 }
 private void start(String m){
  if(!mode.isEmpty())return;mode=m;eventId=UUID.randomUUID();scores.clear();opponents.clear();end=System.currentTimeMillis()+duration*1000L;
  getServer().broadcastMessage("§d✦ Ивент NEXORA: "+name()+"! §f"+duration/60+" мин., приз "+prize+" монет. /event");
 }
 private String name(){return mode.equals("farm")?"Фермерская гонка":"PvP-турнир";}
 private void finish(){
  var winner=scores.entrySet().stream().sorted(Comparator.<Map.Entry<UUID,Score>>comparingInt(e->-e.getValue().points()).thenComparing(e->e.getKey().toString())).findFirst().orElse(null);
  String event=mode;UUID round=eventId;mode="";next=System.currentTimeMillis()+interval*60000L;scores.clear();opponents.clear();
  if(winner==null){getServer().broadcastMessage("§7Ивент завершён без победителя.");return;}
  core.adjustGameplayBalance(winner.getKey(),prize,"EVENT_PRIZE:"+round).whenComplete((ok,error)->{
   try{getServer().getScheduler().scheduleTask(this,()->{
    if(error==null)getServer().broadcastMessage("§dПобедитель ивента: §f"+winner.getValue().name()+" §6+"+prize+" монет!");
    else getLogger().error("Prize not confirmed: "+event+" "+round,error);
   });}catch(RuntimeException ignored){}
  });
 }
 private void point(Player p){scores.compute(p.getUniqueId(),(id,old)->new Score(p.getName(),old==null?1:old.points()+1));}
 @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true)
 public void crop(BlockBreakEvent e){
  if(!Set.of("nexora_dungeon","nexora_event_arena").contains(e.getPlayer().getLevel().getFolderName())&&mode.equals("farm")&&System.currentTimeMillis()<end&&e.getPlayer().isSurvival()&&!e.getInstaBreak()&&e.getBlock().getDamage()==7&&e.getBlock() instanceof BlockCrops&&e.getDrops().length>0)point(e.getPlayer());
 }
 @EventHandler(priority=EventPriority.MONITOR)
 public void death(PlayerDeathEvent e){
  if(Set.of("nexora_dungeon","nexora_event_arena").contains(e.getEntity().getLevel().getFolderName())||!mode.equals("pvp")||System.currentTimeMillis()>=end||!(e.getEntity().getLastDamageCause() instanceof EntityDamageByEntityEvent damage))return;
  Entity d=damage.getDamager();Player killer=d instanceof Player p?p:d instanceof EntityProjectile shot&&shot.shootingEntity instanceof Player p?p:null;
  Player victim=e.getEntity();if(killer==null||!killer.isSurvival()||!victim.isSurvival()||killer==victim)return;
  if(opponents.computeIfAbsent(killer.getUniqueId(),u->new HashSet<>()).add(victim.getUniqueId()))point(killer);
 }
 @Override public boolean onCommand(CommandSender s,Command cmd,String label,String[] a){
  if(cmd.getName().equals("eventadmin")){
   if(!s.hasPermission("nexora.events.admin"))return true;
   if(a.length!=1){s.sendMessage("§e/eventadmin farm|pvp|stop");return true;}
   if(a[0].equals("stop")){mode="";scores.clear();opponents.clear();next=System.currentTimeMillis()+interval*60000L;getServer().broadcastMessage("§eИвент остановлен без награды.");}
   else if(mode.isEmpty()&&Set.of("farm","pvp").contains(a[0]))start(a[0]);else s.sendMessage("§cНеверный тип или ивент уже идёт.");return true;
  }
  if(s instanceof Player p){
   List<ChestUI.Button> buttons=new ArrayList<>();
   if(mode.isEmpty())buttons.add(new ChestUI.Button(22,347,"§7Сейчас нет ивента",null,"§7Автоинтервал: "+interval+" мин.","§7Приз: §6"+prize+" монет"));
   else{
    buttons.add(new ChestUI.Button(13,399,"§d"+name(),null,"§7Осталось: "+Math.max(0,(end-System.currentTimeMillis())/1000)+" сек.","§7Приз: §6"+prize+" монет"));
    List<Score> top=scores.values().stream().sorted(Comparator.comparingInt(Score::points).reversed()).limit(5).toList();
    for(int i=0;i<top.size();i++){Score r=top.get(i);buttons.add(new ChestUI.Button(20+i,266,"§6#"+(i+1)+" §f"+r.name(),null,"§7Очки: §a"+r.points()));}
    buttons.add(new ChestUI.Button(31,339,"§bТвои очки: "+scores.getOrDefault(p.getUniqueId(),new Score("",0)).points(),null));
   }
   buttons.add(new ChestUI.Button(45,262,"§7Назад",q->getServer().dispatchCommand(q,"menu")));
   buttons.add(new ChestUI.Button(50,347,"§aОбновить",q->getServer().dispatchCommand(q,"event")));
   ui.open(p,"ИВЕНТЫ",buttons);return true;
  }
  if(mode.isEmpty()){s.sendMessage("§7Сейчас нет ивента. Автоинтервал "+interval+" мин.");return true;}
  s.sendMessage("§d"+name()+" §fосталось "+Math.max(0,(end-System.currentTimeMillis())/1000)+" сек.");
  scores.values().stream().sorted(Comparator.comparingInt(Score::points).reversed()).limit(5).forEach(v->s.sendMessage("§f"+v.name()+" §6"+v.points()));return true;
 }
}
