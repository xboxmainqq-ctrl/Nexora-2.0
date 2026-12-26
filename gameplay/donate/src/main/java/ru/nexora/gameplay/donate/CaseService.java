package ru.nexora.gameplay.donate;

import cn.nukkit.Player;
import cn.nukkit.command.*;
import cn.nukkit.event.*;
import cn.nukkit.event.player.PlayerJoinEvent;
import cn.nukkit.event.player.PlayerQuitEvent;
import cn.nukkit.level.Level;
import cn.nukkit.level.Sound;
import cn.nukkit.level.particle.EnchantParticle;
import cn.nukkit.level.particle.HappyVillagerParticle;
import cn.nukkit.math.Vector3;
import ru.nexora.nukkit.NexoraPlugin;
import ru.nexora.gameplay.ui.ChestUI;
import ru.nexora.players.storage.CaseCatalog;
import ru.nexora.players.storage.CaseCatalog.Prize;
import ru.nexora.players.storage.GameplayRepository.CaseType;
import ru.nexora.players.model.RankDefinition;
import java.util.*;

import static ru.nexora.gameplay.donate.CaseOpeningFlow.*;

final class CaseService implements Listener {
 private final DonatePlugin plugin;
 private final NexoraPlugin core;
 private final ChestUI ui;
 private final CaseOpeningFlow flow=new CaseOpeningFlow();
 private final Map<UUID,UUID> navigation=new HashMap<>();
 private volatile boolean active=true;
 static final int[] FRAME_TICKS={0,7,15,24,34,44};
 static final int REVEAL_TICK=52;
 CaseService(DonatePlugin plugin,NexoraPlugin core,ChestUI ui){this.plugin=plugin;this.core=core;this.ui=ui;}
 private long now(){return System.currentTimeMillis();}
 private Player player(UUID id){return plugin.getServer().getPlayer(id).orElse(null);}
 private void main(Runnable r){
  if(active)try{plugin.getServer().getScheduler().scheduleTask(plugin,()->{if(active)r.run();});}catch(RuntimeException ignored){}
 }
 private void later(Runnable r,int ticks){
  if(active)plugin.getServer().getScheduler().scheduleDelayedTask(plugin,()->{if(active)r.run();},ticks);
 }
 private void msg(Player p,String text){if(p!=null&&p.isOnline())p.sendMessage("§5§lNEXORA §r§8» §r"+text);}
 private UUID navigate(Player p){UUID id=p.getUniqueId(),token=UUID.randomUUID();navigation.put(id,token);flow.invalidate(id);return token;}
 private boolean current(Player p,UUID token){return active&&p.isOnline()&&player(p.getUniqueId())==p&&Objects.equals(navigation.get(p.getUniqueId()),token);}
 private void sound(Player p,Sound s,float pitch){if(p.isOnline()&&p.getLevel()!=null)p.getLevel().addSound(p,s,0.55f,pitch,p);}
 private boolean hub(Player p){return p.getLevel()!=null&&p.getLevel().getFolderName().equalsIgnoreCase("nexora_hub");}
 private boolean freeView(Player p){
  // Nukkit's default crafting grid is a non-permanent idle window, not a foreign menu.
  return !p.formOpen&&!ui.hasOpenOrPending(p)&&p.getTopWindow().filter(inv->inv!=p.getCraftingGrid()).isEmpty();
 }
 private boolean sameView(Player p,Level origin,Vector3 start){
  return p.isOnline()&&p.isAlive()&&p.getLevel()==origin&&p.distanceSquared(start)<=25&&freeView(p);
 }
 private String caseName(CaseType type){return switch(type){case CLASSIC->"Классический (старый)";case TREASURY->"Денежный";case PRIVILEGE->"Привилегии";case NXCOINS->"NXCoins";};}
 private int caseIcon(CaseType t){return switch(t){case CLASSIC->54;case TREASURY->266;case PRIVILEGE->138;case NXCOINS->264;};}
 private String caseColor(CaseType t){return t==CaseType.TREASURY?"§6":"§d";}
 private String keys(int cost){return cost+" "+(cost==1?"ключ":cost>=2&&cost<=4?"ключа":"ключей");}
 private String slug(CaseType t){return switch(t){case PRIVILEGE->"privilege";case TREASURY->"money";case NXCOINS->"nxcoins";default->"classic";};}
 private String description(CaseType t){
  return switch(t){
   case PRIVILEGE->"§7Все 10 донатных привилегий на "+CaseCatalog.RANK_DAYS+" дней";
   case TREASURY->"§7От §65 000 §7до §61 000 000 §7монет";
   case NXCOINS->"§7От §d100 §7до §d1 000 §7NXCoins";
   default->"§7Архив";
  };
 }
 private ChestUI.Button caseCard(int slot,CaseType t,long keys){
  return new ChestUI.Button(slot,caseIcon(t),caseColor(t)+"§l"+caseName(t),q->confirmCase(q,t),
     description(t),"§6Стоимость: "+keys(t.cost),keys>=t.cost?"§aКлючи есть":"§cНедостаточно ключей","§7Нажмите — посмотреть награды и шансы");
 }
 void catalog(Player p){
  if(!p.isOnline())return;UUID token=navigate(p),id=p.getUniqueId();flow.prune(now());
  core.gameplay().wallet(id).whenComplete((w,e)->main(()->{
   if(!current(p,token))return;
   if(e!=null){msg(p,"§cКошелёк недоступен. Попробуйте позже.");return;}
   showCases(p,w.keys());
  }));
 }
 private void showCases(Player p,long available){
  msg(p,"§6Ключей: "+CaseCatalog.grouped(available)+" §7• Если меню не работает: §f/cases privilege §7| §f/cases money §7| §f/cases nxcoins");
  ui.open(p,"§5✦ NEXORA • КЕЙСЫ",List.of(
   new ChestUI.Button(4,399,"§5§l✦ §6КАЗНА NEXORA §5✦",null,"§7Три особых игровых кейса","§6Ключей: "+CaseCatalog.grouped(available),"§7Ключи получаются только за игру"),
   caseCard(20,CaseType.PRIVILEGE,available),
   caseCard(22,CaseType.TREASURY,available),
   caseCard(24,CaseType.NXCOINS,available),
   new ChestUI.Button(11,339,"§eВаши ключи: "+CaseCatalog.grouped(available),null,"§7Общий баланс для всех кейсов"),
   new ChestUI.Button(15,340,"§5§lЧестные шансы",null,"§7Каждое открытие независимо","§7Вероятности видны до списания ключей"),
   new ChestUI.Button(30,340,"§6История наград",q->history(q,false,false),"§7Последние 10 открытий"),
   new ChestUI.Button(32,296,"§aЗаработать ключи",r->dispatch(r,"farmer"),"§7Фермерские задания"),
   new ChestUI.Button(38,276,"§dКонтракты охотника",r->dispatch(r,"hunt")),
   new ChestUI.Button(40,130,"§dАллея кейсов",r->dispatch(r,"casewarp"),"§7Телепорт к физическим кейсам"),
   new ChestUI.Button(42,340,"§dИспытания",r->dispatch(r,"quests")),
   new ChestUI.Button(45,262,"§7Назад",r->dispatch(r,"donate"))));
 }
 private void dispatch(Player p,String command){
  var e=new cn.nukkit.event.player.PlayerCommandPreprocessEvent(p,"/"+command);
  plugin.getServer().getPluginManager().callEvent(e);
  if(!e.isCancelled()&&e.getMessage().startsWith("/")&&e.getMessage().length()>1)plugin.getServer().dispatchCommand(p,e.getMessage().substring(1));
 }
 private int prizeIcon(Prize p){return switch(p.kind()){case MONEY->266;case NXCOINS->264;case RANK->339;};}
 private String prizeTitle(Prize p){return switch(p.kind()){case MONEY->"§6"+p.title();case NXCOINS->"§d"+p.title();case RANK->RankDefinition.get(p.rank()).color()+p.title();};}
 private List<ChestUI.Button> caseButtons(CaseType type,long available,UUID confirmation){
  List<ChestUI.Button> b=new ArrayList<>();
  b.add(new ChestUI.Button(4,caseIcon(type),caseColor(type)+"§l"+caseName(type),null,description(type),"§6Стоимость: "+keys(type.cost),"§7У вас: §e"+CaseCatalog.grouped(available)+" ключей"));
  List<Prize> prizes=CaseCatalog.prizes(type);int[] slots=prizes.size()==10?new int[]{11,12,13,14,15,20,21,22,23,24}:prizes.size()==8?new int[]{11,12,14,15,20,21,23,24}:new int[]{12,13,14,21,22,23};
  for(int i=0;i<prizes.size();i++){
   Prize prize=prizes.get(i);
   List<String> lore=new ArrayList<>(List.of("§6Шанс: "+prize.chance(),"§7Каждое открытие независимо"));
   if(prize.kind()==CaseCatalog.Kind.RANK){
    lore.add("§7Если нельзя выдать без потери ранга:");lore.add("§d"+CaseCatalog.grouped(prize.fallback())+" NXCoins вместо привилегии");
   }
   b.add(new ChestUI.Button(slots[i],prizeIcon(prize),prizeTitle(prize),lore,null));
  }
  if(type==CaseType.PRIVILEGE)b.add(new ChestUI.Button(31,340,"§d§lЗащита рангов",null,"§7Админские и действующие равные/выше ранги","§7Бессрочные или более долгие не заменяются","§7Компенсация указана в каждом призе"));
  else b.add(new ChestUI.Button(31,399,"§6§l100% награда",null,"§7Пустых кейсов нет","§7Выпадает ровно один приз из списка"));
  if(available>=type.cost)b.add(new ChestUI.Button(38,133,"§a§lОткрыть за "+keys(type.cost),q->open(q,type,confirmation),"§7Подтвердить списание ключей","§7Награда сохраняется перед анимацией"));
  else b.add(new ChestUI.Button(38,166,"§c§lНужно "+keys(type.cost),null,"§7У вас "+available+" ключей","§7Ключи за задания и охоту"));
  b.add(new ChestUI.Button(42,152,"§cОтмена",this::catalog,"§7Ничего не списывается"));
  b.add(new ChestUI.Button(45,262,"§7К кейсам",this::catalog));
  return b;
 }
 private void confirmCase(Player p,CaseType type){
  if(!p.isOnline()||!CaseCatalog.current().contains(type))return;
  UUID id=p.getUniqueId(),token=navigate(p);
  core.gameplay().wallet(id).whenComplete((w,e)->main(()->{
   if(!current(p,token))return;
   if(e!=null){msg(p,"§cКошелёк недоступен. Попробуйте позже.");return;}
   Confirmation confirmation=flow.issue(id,type,now());
   msg(p,caseColor(type)+caseName(type)+" §7• Цена: §6"+keys(type.cost)+" §7• У вас: §e"+CaseCatalog.grouped(w.keys()));
   if(w.keys()<type.cost)msg(p,"§cНе хватает "+(type.cost-w.keys())+" ключей. За задания и охоту дают ключи.");
   else msg(p,"§7Кнопка не реагирует? Подтвердите открытие: §f/cases "+slug(type)+" confirm");
   msg(p,"§7Шансы в чате: §f/cases odds "+slug(type));
   ui.open(p,"§5✦ NEXORA • "+caseName(type),caseButtons(type,w.keys(),confirmation.nonce()));
  }));
 }
 private CaseType parseCase(String raw){return switch(raw.toLowerCase(Locale.ROOT)){case "privilege","rank"->CaseType.PRIVILEGE;case "money","treasury"->CaseType.TREASURY;case "nxcoins","coins"->CaseType.NXCOINS;default->null;};}
 private void odds(Player p,CaseType t){
  msg(p,"§6"+caseName(t)+" §7• "+keys(t.cost));
  for(Prize prize:CaseCatalog.prizes(t)){
   String text="§6"+prize.chance()+" §7— "+prizeTitle(prize);
   if(prize.kind()==CaseCatalog.Kind.RANK)text+=" §7/ компенсация §d"+prize.fallback()+" NXCoins";
   p.sendMessage(text);
  }
  p.sendMessage("§7Открыть: /cases "+slug(t)+" confirm");
 }
 void command(Player p,String[] a){
  if(a.length==0){catalog(p);return;}
  if(a[0].equalsIgnoreCase("history")&&a.length<=2){history(p,a.length==2&&a[1].equalsIgnoreCase("text"),false);return;}
  if(a[0].equalsIgnoreCase("last")&&a.length==1){history(p,true,true);return;}
  if(a.length==2&&a[0].equalsIgnoreCase("odds")){
   CaseType t=parseCase(a[1]);if(t!=null){odds(p,t);return;}
  }
  CaseType t=parseCase(a[0]);
  if(t!=null&&a.length==1){confirmCase(p,t);return;}
  if(t!=null&&a.length==2&&a[1].equalsIgnoreCase("confirm")){open(p,t,null);return;}
  msg(p,"§e/cases [privilege|money|nxcoins] [confirm] §7| §e/cases odds <тип> §7| §e/cases history");
 }
 private void history(Player p,boolean text,boolean last){
  UUID id=p.getUniqueId(),token=navigate(p);
  core.gameplay().caseHistory(id).whenComplete((rows,error)->main(()->{
   if(!current(p,token))return;
   if(error!=null){msg(p,"§cИстория недоступна.");return;}
   if(text){
    if(rows.isEmpty()){msg(p,"§7Кейсы пока не открывались.");return;}
    msg(p,last?"§6Последняя награда":"§6История кейсов");
    for(var row:rows.subList(0,last?1:rows.size()))msg(p,"§d"+row.reward()+" §7• "+historyType(row.type())+" • "+row.date()+" UTC");
    return;
   }
   List<ChestUI.Button> buttons=new ArrayList<>();int[] slots={10,11,12,13,14,15,16,19,20,21};
   for(int i=0;i<rows.size();i++){var row=rows.get(i);buttons.add(new ChestUI.Button(slots[i],339,"§a"+row.reward(),null,"§7"+historyType(row.type()),"§7"+row.date()+" UTC"));}
   if(rows.isEmpty())buttons.add(new ChestUI.Button(22,340,"§7Кейсы пока не открывались",null));
   buttons.add(new ChestUI.Button(45,262,"§7Назад",this::catalog));
   msg(p,"§7История в чате: §f/cases history text");
   ui.open(p,"§5✦ ИСТОРИЯ КЕЙСОВ",buttons);
  }));
 }
 private String historyType(String raw){try{return caseName(CaseType.valueOf(raw));}catch(IllegalArgumentException ex){return "Кейс";}}
 private void open(Player p,CaseType type,UUID confirmation){
  if(!active||!p.isOnline()||!p.isAlive()||!CaseCatalog.current().contains(type))return;
  UUID id=p.getUniqueId();
  Receipt old=flow.takeNotice(id,now());if(old!=null)present(p,old,false);
  Begin b=flow.begin(id,type,confirmation,now());
  if(b.decision()==Decision.BUSY){msg(p,"§eОткрытие уже выполняется. Дождитесь награды.");return;}
  if(b.decision()==Decision.STALE){msg(p,"§eПодтверждение устарело. Откройте /cases "+slug(type)+" заново.");return;}
  Ticket ticket=b.ticket();
  // Invalidate stale navigation so an earlier async menu cannot replace the result of this request.
  navigation.remove(id);
  msg(p,"§7Проверяем ключи и открываем §d"+caseName(type)+"§7. Цена: §6"+keys(type.cost));
  // Closing our own virtual window is safe; no real-chest animation or inventory edits.
  try{ui.close(p);}catch(RuntimeException e){plugin.getLogger().warning("Case menu close failed; processing explicit confirmation.");}
  try{core.gameplay().openCase(id,type).whenComplete((reward,error)->main(()->{
   if(error!=null){
    if(!flow.fail(ticket))return;Player q=player(id);
    if(q!=null)failure(q,type,error);return;
   }
   if(!flow.commit(ticket,reward))return;
   Player q=player(id);
   if(q==null||!q.isOnline()){flow.finish(ticket,false,now());return;}
   // Reward and history have already committed atomically. No prize work is carried out by the animation.
   try{
    core.refreshGameplayProfile(q);
    if(q!=p||flow.detached(ticket)){reveal(ticket,q,false);return;}
    msg(q,"§aНаграда сохранена. §dОткрываем кейс…");
    animate(ticket,q);
   }catch(RuntimeException e){
    plugin.getLogger().warning("Case presentation failed, reward is already committed: "+ticket.nonce());
    reveal(ticket,q,false);
   }
  }));}catch(RuntimeException e){if(flow.fail(ticket))failure(p,type,e);}
 }
 private void failure(Player p,CaseType type,Throwable error){
  UUID id=p.getUniqueId();
  core.gameplay().wallet(id).whenComplete((w,e)->main(()->{
   if(player(id)!=p||!p.isOnline())return;
   if(e==null&&w.keys()<type.cost){
    msg(p,"§cНе хватает ключей: нужно "+type.cost+", у вас "+w.keys()+".");
   }else{
    msg(p,"§cКейс не открыт: профиль или лимит кошелька недоступен.");
    plugin.getLogger().warning("Case request failed for "+id+": "+error.getClass().getSimpleName());
   }
   msg(p,"§7Проверьте результат: §f/cases last §7или §f/cases history text");
  }));
 }
 static String progress(int shown,int total){
  return "§6"+"◆".repeat(Math.max(0,shown))+"§8"+"◇".repeat(Math.max(0,total-shown));
 }
 private void animate(Ticket ticket,Player p){
  Level level=p.getLevel();Vector3 start=new Vector3(p.x,p.y,p.z);boolean display=hub(p);
  if(display&&sameView(p,level,start))p.sendTitle("§5§l✦ §d"+caseName(ticket.type())+" §5✦","§7Награда сохранена",0,15,4);
  for(int i=0;i<FRAME_TICKS.length;i++){
   final int frame=i;
   Runnable draw=()->{
    if(flow.receipt(ticket)==null)return;
    Player q=player(ticket.player());
    if(q!=p||q==null||!q.isOnline()){reveal(ticket,q,false);return;}
    if(!sameView(q,level,start))return;
    try{
     q.sendActionBar("§d§l"+caseName(ticket.type())+" §r"+progress(frame+1,FRAME_TICKS.length)+" §7Открытие…");
     sound(q,frame==0?Sound.RANDOM_CHESTOPEN:Sound.NOTE_PLING,0.75f+frame*0.14f);
     if(display){
      double angle=frame*Math.PI/3;
      for(int j=0;j<3;j++){
       double a=angle+j*Math.PI*2/3;
       q.getLevel().addParticle(new EnchantParticle(q.add(Math.cos(a)*0.8,0.8+frame*0.1,Math.sin(a)*0.8)),q);
      }
     }
    }catch(RuntimeException ignored){/* visual effect is optional, committed reward unaffected */}
   };
   if(FRAME_TICKS[i]==0)draw.run();else later(draw,FRAME_TICKS[i]);
  }
  later(()->{
   Player q=player(ticket.player());boolean safe=q==p&&sameView(p,level,start);
   reveal(ticket,q,safe);
  },REVEAL_TICK);
 }
 private void reveal(Ticket ticket,Player p,boolean visual){
  boolean online=p!=null&&p.isOnline();Receipt receipt=flow.finish(ticket,online,now());
  if(receipt!=null)present(p,receipt,visual);
 }
 private void present(Player p,Receipt receipt,boolean visual){
  if(p==null||!p.isOnline())return;
  var r=receipt.reward();CaseType type=receipt.ticket().type();
  // Always report text first; fake-chest or title errors can never hide the durable prize.
  msg(p,"§6Награда: §d"+r.message()+" §a(уже начислена)");
  if(!visual){msg(p,"§7Результат сохранён: /cases last");return;}
  try{
   if(hub(p)){
    p.sendTitle("§6§l✦ ВАША НАГРАДА ✦","§d"+r.message(),3,34,8);
    for(int i=0;i<6;i++)p.getLevel().addParticle(new HappyVillagerParticle(p.add(Math.cos(i*Math.PI/3)*0.9,1.1,Math.sin(i*Math.PI/3)*0.9)),p);
   }else p.sendActionBar("§6Награда: §d"+r.message());
   sound(p,Sound.RANDOM_LEVELUP,1.2f);
   // Do not steal focus from another real or virtual menu opened during the animation.
   if(!hub(p)||!freeView(p)||!p.isAlive())return;
   ui.open(p,"§5✦ NEXORA • ВАША НАГРАДА",List.of(
    new ChestUI.Button(4,399,"§6§l✦ ПОЗДРАВЛЯЕМ! ✦",null,"§7Кейс: "+caseName(type)),
    new ChestUI.Button(22,caseIcon(type),"§d§l"+r.message(),null,"§aНаграда уже зачислена","§7Результат сохранён в истории"),
    new ChestUI.Button(31,340,"§6История наград",q->history(q,false,false)),
    new ChestUI.Button(45,262,"§7К кейсам",this::catalog)));
  }catch(RuntimeException e){plugin.getLogger().warning("Case reward presentation failed (reward saved): "+receipt.ticket().nonce());}
 }
 @EventHandler public void quit(PlayerQuitEvent e){
  UUID id=e.getPlayer().getUniqueId();navigation.remove(id);flow.quit(id,now());
 }
 @EventHandler public void join(PlayerJoinEvent e){
  Player p=e.getPlayer();UUID id=p.getUniqueId();
  later(()->{if(player(id)==p&&p.isOnline()){Receipt receipt=flow.takeNotice(id,now());if(receipt!=null){core.refreshGameplayProfile(p);present(p,receipt,false);}}},20);
 }
 boolean admin(CommandSender s,String[] a){
  if(!(s instanceof ConsoleCommandSender)||!s.hasPermission("nexora.donate.admin")){s.sendMessage("§cТолько консоль.");return true;}
  if(a.length!=1||!a[0].equalsIgnoreCase("status")){s.sendMessage("§e/caseadmin status");return true;}
  int count=CaseCatalog.current().stream().mapToInt(t->CaseCatalog.prizes(t).size()).sum();
  s.sendMessage("NEXORA Cases 0.8: types="+CaseCatalog.current().size()+", prizes="+count+", donorRanks="+CaseCatalog.prizes(CaseType.PRIVILEGE).size()+", animationTicks="+REVEAL_TICK);
  for(CaseType type:CaseCatalog.current()){
   List<Prize> prizes=CaseCatalog.prizes(type);int points=prizes.stream().mapToInt(Prize::points).sum();
   s.sendMessage(type.name()+": keys="+type.cost+", prizes="+prizes.size()+", odds="+points+"/"+CaseCatalog.SCALE+" (100%)");
   s.sendMessage(String.join(" | ",prizes.stream().map(p->p.chance()+" "+p.title()).toList()));
  }return true;
 }
 void close(){active=false;flow.clear();navigation.clear();}
}
