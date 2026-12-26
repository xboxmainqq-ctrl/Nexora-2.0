package ru.nexora.gameplay.donate;

import cn.nukkit.Player;
import cn.nukkit.command.*;
import cn.nukkit.event.*;
import cn.nukkit.event.player.PlayerInteractEvent;
import cn.nukkit.item.Item;
import cn.nukkit.nbt.tag.CompoundTag;
import cn.nukkit.plugin.PluginBase;
import cn.nukkit.level.particle.HeartParticle;
import cn.nukkit.level.particle.FlameParticle;
import ru.nexora.nukkit.NexoraPlugin;
import ru.nexora.players.storage.GameplayRepository.CaseType;
import ru.nexora.players.storage.CaseCatalog;
import ru.nexora.players.storage.CaseCatalog.Prize;
import ru.nexora.players.model.RankDefinition;
import ru.nexora.gameplay.ui.ChestUI;
import java.util.*;

public final class DonatePlugin extends PluginBase implements Listener {
 private record Cosmetic(String sku,String name,int icon,long price){}
 private static final List<Cosmetic> GOODS=List.of(new Cosmetic("spark","§dИскра NEXORA",339,25),new Cosmetic("crown","§6Знак короны",339,60),new Cosmetic("feather","§bКрыло NEXORA",288,100));
 private final Set<UUID> busy=new HashSet<>();private final Map<UUID,Long> effectDelay=new HashMap<>();
 private ChestUI ui;private NexoraPlugin core;private volatile boolean active;
 @Override public void onEnable(){ui=(ChestUI)getServer().getPluginManager().getPlugin("NEXORA_UI");core=(NexoraPlugin)getServer().getPluginManager().getPlugin("NEXORA");active=true;getServer().getPluginManager().registerEvents(this,this);}
 private void main(Runnable r){if(active)try{getServer().getScheduler().scheduleTask(this,r);}catch(RuntimeException ignored){}}
 private void wallet(Player p,String mode){
  UUID id=p.getUniqueId();
  core.gameplay().wallet(id).whenComplete((w,error)->main(()->{
    Player q=getServer().getPlayer(id).orElse(null);if(q==null)return;if(error!=null){q.sendMessage("§cОшибка загрузки кошелька.");return;}
    if(mode.equals("nexcoins")){q.sendMessage("§6NXCoins: "+w.coins()+" §eКлючи: "+w.keys());return;}
    if(mode.equals("cases")){showCases(q,w.keys());return;}
    if(mode.equals("donate")){ui.open(q,"§5✦ NEXORA • ДОНАТ",List.of(
       new ChestUI.Button(13,388,"§6NXCoins: "+w.coins(),null,"§7Вторая игровая валюта"),
       new ChestUI.Button(20,54,"§eКейсы",r->wallet(r,"cases")),new ChestUI.Button(24,266,"§dМагазин предметов",r->wallet(r,"donshop")),
       new ChestUI.Button(31,339,"§bПривилегии",r->getServer().dispatchCommand(r,"ranks")),new ChestUI.Button(45,262,"§7Назад",r->getServer().dispatchCommand(r,"menu"))));return;}
    List<ChestUI.Button> buttons=new ArrayList<>();buttons.add(new ChestUI.Button(4,388,"§6Кошелёк: "+w.coins()+" NXCoins",null));
    for(int i=0;i<GOODS.size();i++){Cosmetic item=GOODS.get(i);boolean owned=w.cosmetics().containsKey(item.sku());boolean claimed=Boolean.TRUE.equals(w.cosmetics().get(item.sku()));
       buttons.add(new ChestUI.Button(20+i*2,item.icon(),item.name(),r->{if(!owned)purchase(r,item);else if(!claimed)claim(r,item);else r.sendMessage("§eПредмет уже получен.");},owned?(claimed?"§aПолучено":"§aНажмите получить"):"§6Цена: "+item.price()+" NXCoins","§7Косметический предмет, без боевых бонусов"));
    }buttons.add(new ChestUI.Button(45,262,"§7Назад",r->wallet(r,"donate")));ui.open(q,"§5✦ NEXORA • ДОНАТ-ШОП",buttons);
  }));
 }
 private String caseName(CaseType type){return switch(type){case CLASSIC->"Классический (старый)";case TREASURY->"Денежный";case PRIVILEGE->"Привилегии";case NXCOINS->"NXCoins";};}
 private int caseIcon(CaseType t){return switch(t){case CLASSIC->54;case TREASURY->266;case PRIVILEGE->138;case NXCOINS->264;};}
 private String caseColor(CaseType t){return t==CaseType.TREASURY?"§6":"§d";}
 private String keys(int cost){return cost+" "+(cost==1?"ключ":cost>=2&&cost<=4?"ключа":"ключей");}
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
 private void showCases(Player p,long available){
  ui.open(p,"§5✦ NEXORA • КЕЙСЫ",List.of(
   new ChestUI.Button(4,399,"§5§l✦ §6КАЗНА NEXORA §5✦",null,"§7Три особых игровых кейса","§6Ключей: "+CaseCatalog.grouped(available),"§7Ключи получаются только за игру"),
   caseCard(20,CaseType.PRIVILEGE,available),
   caseCard(22,CaseType.TREASURY,available),
   caseCard(24,CaseType.NXCOINS,available),
   new ChestUI.Button(11,339,"§eВаши ключи: "+CaseCatalog.grouped(available),null,"§7Общий баланс для всех кейсов"),
   new ChestUI.Button(15,340,"§5§lЧестные шансы",null,"§7Каждое открытие независимо","§7Вероятности видны до списания ключей"),
   new ChestUI.Button(30,340,"§6История наград",this::caseHistory,"§7Последние 10 открытий"),
   new ChestUI.Button(32,296,"§aЗаработать ключи",r->getServer().dispatchCommand(r,"farmer"),"§7Фермерские задания"),
   new ChestUI.Button(38,276,"§dКонтракты охотника",r->getServer().dispatchCommand(r,"hunt")),
   new ChestUI.Button(42,340,"§dИспытания",r->getServer().dispatchCommand(r,"quests")),
   new ChestUI.Button(45,262,"§7Назад",r->wallet(r,"donate"))));
 }
 private int prizeIcon(Prize p){return switch(p.kind()){case MONEY->266;case NXCOINS->264;case RANK->339;};}
 private String prizeTitle(Prize p){return switch(p.kind()){case MONEY->"§6"+p.title();case NXCOINS->"§d"+p.title();case RANK->RankDefinition.get(p.rank()).color()+p.title();};}
 private List<ChestUI.Button> caseButtons(CaseType type,long available){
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
  if(available>=type.cost)b.add(new ChestUI.Button(38,133,"§a§lОткрыть за "+keys(type.cost),q->openCase(q,type),"§7Подтвердить списание ключей","§7Награда сразу зачисляется"));
  else b.add(new ChestUI.Button(38,166,"§c§lНужно "+keys(type.cost),null,"§7У вас "+available+" ключей","§7Ключи за задания и охоту"));
  b.add(new ChestUI.Button(42,152,"§cОтмена",q->wallet(q,"cases"),"§7Ничего не списывается"));
  b.add(new ChestUI.Button(45,262,"§7К кейсам",q->wallet(q,"cases")));
  return b;
 }
 private void confirmCase(Player p,CaseType type){
  if(!CaseCatalog.current().contains(type))return;
  UUID id=p.getUniqueId();
  core.gameplay().wallet(id).whenComplete((w,e)->main(()->getServer().getPlayer(id).ifPresent(q->{
   if(q!=p)return;
   if(e!=null){q.sendMessage("§cКошелёк недоступен.");return;}
   ui.open(q,"§5✦ NEXORA • "+caseName(type),caseButtons(type,w.keys()));
  })));
 }
 private CaseType parseCase(String raw){return switch(raw.toLowerCase(Locale.ROOT)){case "privilege","rank"->CaseType.PRIVILEGE;case "money","treasury"->CaseType.TREASURY;case "nxcoins","coins"->CaseType.NXCOINS;default->null;};}
 private void odds(Player p,CaseType t){
  p.sendMessage("§5§lNEXORA §r§8» §6"+caseName(t)+" §7• "+keys(t.cost));
  for(Prize prize:CaseCatalog.prizes(t)){
   String text="§6"+prize.chance()+" §7— "+prizeTitle(prize);
   if(prize.kind()==CaseCatalog.Kind.RANK)text+=" §7/ компенсация §d"+prize.fallback()+" NXCoins";
   p.sendMessage(text);
  }
  p.sendMessage("§7Открыть: /cases "+(t==CaseType.PRIVILEGE?"privilege":t==CaseType.TREASURY?"money":"nxcoins")+" confirm");
 }
 private void casesCommand(Player p,String[] a){
  if(a.length==0){wallet(p,"cases");return;}
  if(a.length==2&&a[0].equalsIgnoreCase("odds")){
   CaseType t=parseCase(a[1]);if(t!=null){odds(p,t);return;}
  }
  CaseType t=parseCase(a[0]);
  if(t!=null&&a.length==1){confirmCase(p,t);return;}
  if(t!=null&&a.length==2&&a[1].equalsIgnoreCase("confirm")){openCase(p,t);return;}
  p.sendMessage("§e/cases [privilege|money|nxcoins] [confirm] §7| §e/cases odds <тип>");
 }
 private void caseHistory(Player p){
  UUID id=p.getUniqueId();
  core.gameplay().caseHistory(id).whenComplete((rows,error)->main(()->getServer().getPlayer(id).ifPresent(q->{
   if(error!=null){q.sendMessage("§cИстория недоступна.");return;}
   List<ChestUI.Button> buttons=new ArrayList<>();int[] slots={10,11,12,13,14,15,16,19,20,21};
   for(int i=0;i<rows.size();i++){var row=rows.get(i);String type;try{type=caseName(CaseType.valueOf(row.type()));}catch(IllegalArgumentException ex){type="Кейс";}
    buttons.add(new ChestUI.Button(slots[i],339,"§a"+row.reward(),null,"§7"+type,"§7"+row.date()+" UTC"));}
   if(rows.isEmpty())buttons.add(new ChestUI.Button(22,340,"§7Кейсы пока не открывались",null));
   buttons.add(new ChestUI.Button(45,262,"§7Назад",v->wallet(v,"cases")));ui.open(q,"§5✦ ИСТОРИЯ КЕЙСОВ",buttons);
  })));
 }
 private void daily(Player p,boolean claim){
  UUID id=p.getUniqueId();
  if(claim){
   if(!busy.add(id))return;
   core.gameplay().claimDaily(id).whenComplete((reward,error)->main(()->{busy.remove(id);getServer().getPlayer(id).ifPresent(q->{
    if(error!=null){q.sendMessage("§eНаграда уже получена или профиль недоступен.");return;}
    core.refreshGameplayProfile(q);q.sendMessage("§aЕжедневный подарок: "+reward.message());daily(q,false);
   });}));return;
  }
  core.gameplay().dailyClaimed(id).whenComplete((used,error)->main(()->getServer().getPlayer(id).ifPresent(q->{
   if(error!=null){q.sendMessage("§cПодарок недоступен.");return;}
   ui.open(q,"§5✦ ЕЖЕДНЕВНЫЙ ПОДАРОК",List.of(new ChestUI.Button(22,388,used?"§7Уже получен":"§aЗабрать подарок",used?null:v->daily(v,true),"§7100 монет + 2 NXCoins","§7Обновление в 00:00 UTC")));
  })));
 }
 private void openCase(Player p,CaseType type){
  if(!p.isOnline()||!CaseCatalog.current().contains(type))return;
  UUID id=p.getUniqueId();if(!busy.add(id)){p.sendMessage("§eОткрытие уже выполняется.");return;}
  core.gameplay().openCase(id,type).whenComplete((r,error)->main(()->{
    busy.remove(id);getServer().getPlayer(id).ifPresent(q->{
      if(error!=null){q.sendMessage("§cОткрытие не выполнено: нужны "+keys(type.cost)+" и свободный лимит кошелька.");return;}
      core.refreshGameplayProfile(q);
      q.sendMessage("§5§lNEXORA §r§8» §6Награда: §d"+r.message());
      ui.open(q,"§5✦ NEXORA • ВАША НАГРАДА",List.of(
       new ChestUI.Button(4,399,"§6§l✦ ПОЗДРАВЛЯЕМ! ✦",null,"§7Кейс: "+caseName(type)),
       new ChestUI.Button(22,caseIcon(type),"§d§l"+r.message(),null,"§aНаграда уже зачислена","§7Результат сохранён в истории"),
       new ChestUI.Button(31,340,"§6История наград",this::caseHistory),
       new ChestUI.Button(45,262,"§7К кейсам",v->wallet(v,"cases"))));
    });
  }));
 }
 private void purchase(Player p,Cosmetic c){
  UUID id=p.getUniqueId();if(!busy.add(id))return;
  core.gameplay().buyCosmetic(id,c.sku(),c.price()).whenComplete((r,error)->main(()->{
    busy.remove(id);getServer().getPlayer(id).ifPresent(q->{if(error!=null){q.sendMessage("§cНедостаточно NXCoins или предмет уже куплен.");return;}q.sendMessage("§aКуплено! Нажми предмет ещё раз для выдачи.");wallet(q,"donshop");});
  }));
 }
 private void claim(Player p,Cosmetic c){
  UUID id=p.getUniqueId();Item i=Item.get(c.icon());i.setCustomName(c.name());i.setLore("§7Косметика NEXORA","§7Нажмите для эффекта","§7Владелец: "+p.getName());
  CompoundTag tag=i.hasCompoundTag()?i.getNamedTag():new CompoundTag();tag.putString("nx_cosmetic",c.sku()).putString("nx_owner",id.toString());i.setNamedTag(tag);
  if(!p.getInventory().canAddItem(i)){p.sendMessage("§cОсвободи место в инвентаре.");return;}
  if(!busy.add(id))return;
  core.gameplay().claimCosmetic(id,c.sku()).whenComplete((r,error)->main(()->{
   busy.remove(id);Player q=getServer().getPlayer(id).orElse(null);
   if(error!=null){if(q!=null)q.sendMessage("§cПредмет уже выдан или недоступен.");return;}
   if(q!=null&&q.getInventory().canAddItem(i)){Item[] leftover=q.getInventory().addItem(i);q.save(false);if(leftover.length==0){q.sendMessage("§aКосметика выдана.");return;}}
   getLogger().warning("Cosmetic claim requires manual review "+id+" "+c.sku());if(q!=null)q.sendMessage("§eВыдача требует проверки администратором.");
  }));
 }
 @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
 public void use(PlayerInteractEvent e){
  Item i=e.getItem();if(i==null||!i.hasCompoundTag()||!i.getNamedTag().contains("nx_cosmetic"))return;
  e.setCancelled(true);Player p=e.getPlayer();UUID id=p.getUniqueId();if(!id.toString().equals(i.getNamedTag().getString("nx_owner")))return;
  long now=System.currentTimeMillis();if(effectDelay.getOrDefault(id,0L)>now)return;effectDelay.put(id,now+2500);
  if(i.getNamedTag().getString("nx_cosmetic").equals("spark"))p.getLevel().addParticle(new FlameParticle(p.add(0,1.8,0)));else p.getLevel().addParticle(new HeartParticle(p.add(0,1.8,0)));p.sendPopup("§d✦ NEXORA");
 }
 @Override public boolean onCommand(CommandSender s,Command c,String label,String[] a){
  if(c.getName().equals("caseadmin")){
   if(!(s instanceof ConsoleCommandSender)||!s.hasPermission("nexora.donate.admin")){s.sendMessage("§cТолько консоль.");return true;}
   if(a.length!=1||!a[0].equalsIgnoreCase("status")){s.sendMessage("§e/caseadmin status");return true;}
   int count=CaseCatalog.current().stream().mapToInt(t->CaseCatalog.prizes(t).size()).sum();
   s.sendMessage("NEXORA Cases 0.6: types="+CaseCatalog.current().size()+", prizes="+count+", donorRanks="+CaseCatalog.prizes(CaseType.PRIVILEGE).size());
   for(CaseType type:CaseCatalog.current()){
    List<Prize> prizes=CaseCatalog.prizes(type);int points=prizes.stream().mapToInt(Prize::points).sum();
    s.sendMessage(type.name()+": keys="+type.cost+", prizes="+prizes.size()+", odds="+points+"/"+CaseCatalog.SCALE+" (100%)");
    s.sendMessage(String.join(" | ",prizes.stream().map(p->p.chance()+" "+p.title()).toList()));
   }
   return true;
  }
  if(c.getName().equals("donateadmin")){
   if(!s.hasPermission("nexora.donate.admin"))return true;
   if(a.length!=3||!Set.of("coins","keys").contains(a[1])){s.sendMessage("§e/donateadmin <ник> coins|keys <число>");return true;}
   Player target=getServer().getPlayerExact(a[0]);long v;
   try{v=Long.parseLong(a[2]);}catch(NumberFormatException e){v=0;}
   if(target==null||v<=0||v>10000){s.sendMessage("§cИгрок должен быть онлайн, число 1–10000.");return true;}
   final long amount=v;core.gameplay().grant(target.getUniqueId(),a[1].equals("coins")?amount:0,a[1].equals("keys")?amount:0).whenComplete((r,e)->main(()->{s.sendMessage(e==null?"§aНачислено.":"§cОшибка начисления.");if(e==null){target.sendMessage("§aПолучено "+amount+" "+a[1]);getLogger().info("GRANT "+s.getName()+" -> "+target.getName()+" "+a[1]+" "+amount);}}));return true;
  }
  if(!(s instanceof Player p)){s.sendMessage("Только игрок.");return true;}if(c.getName().equals("daily")){daily(p,a.length==1&&a[0].equalsIgnoreCase("claim"));return true;}if(c.getName().equals("cases")){casesCommand(p,a);return true;}wallet(p,c.getName());return true;
 }
 @Override public void onDisable(){active=false;}
}
