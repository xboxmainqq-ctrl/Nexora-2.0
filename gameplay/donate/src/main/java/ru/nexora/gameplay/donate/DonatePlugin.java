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
import ru.nexora.players.storage.GameplayRepository.Wallet;
import ru.nexora.gameplay.ui.ChestUI;
import java.util.*;

public final class DonatePlugin extends PluginBase implements Listener {
 private record Cosmetic(String sku,String name,int icon,long price){}
 private static final List<Cosmetic> GOODS=List.of(new Cosmetic("spark","§dИскра NEXORA",339,25),new Cosmetic("crown","§6Знак короны",339,60),new Cosmetic("feather","§bКрыло NEXORA",288,100));
 private final Set<UUID> busy=new HashSet<>();private final Map<UUID,Long> effectDelay=new HashMap<>();
 private ChestUI ui;private NexoraPlugin core;private CaseService cases;private volatile boolean active;
 @Override public void onEnable(){ui=(ChestUI)getServer().getPluginManager().getPlugin("NEXORA_UI");core=(NexoraPlugin)getServer().getPluginManager().getPlugin("NEXORA");active=true;cases=new CaseService(this,core,ui);getServer().getPluginManager().registerEvents(this,this);getServer().getPluginManager().registerEvents(cases,this);}
 private void main(Runnable r){if(active)try{getServer().getScheduler().scheduleTask(this,r);}catch(RuntimeException ignored){}}
 private void wallet(Player p,String mode){
  if(mode.equals("cases")){cases.catalog(p);return;}
  UUID id=p.getUniqueId();
  core.gameplay().wallet(id).whenComplete((w,error)->main(()->{
    Player q=getServer().getPlayer(id).orElse(null);if(q==null)return;if(error!=null){q.sendMessage("§cОшибка загрузки кошелька.");return;}
    if(mode.equals("nexcoins")){q.sendMessage("§6NXCoins: "+w.coins()+" §eКлючи: "+w.keys());return;}
    if(mode.equals("donate")){ui.open(q,"§5✦ NEXORA • ДОНАТ",List.of(
       new ChestUI.Button(13,388,"§6NXCoins: "+w.coins(),null,"§7Вторая игровая валюта"),
       new ChestUI.Button(20,54,"§eКейсы",r->wallet(r,"cases")),new ChestUI.Button(24,266,"§dМагазин предметов",r->wallet(r,"donshop")),
       new ChestUI.Button(31,339,"§bПривилегии",r->getServer().dispatchCommand(r,"ranks")),
       new ChestUI.Button(22,276,"§6Донат-снаряжение",r->gear(r,""),"§7Уникальные предметы и наборы"),new ChestUI.Button(45,262,"§7Назад",r->getServer().dispatchCommand(r,"menu"))));return;}
    ui.open(q,"§5✦ NEXORA • ДОНАТ-ШОП",shopButtons(w));
  }));
 }
 private void gear(Player p,String category){
  String command="donorgear"+(category.isBlank()?"":" "+category);
  var e=new cn.nukkit.event.player.PlayerCommandPreprocessEvent(p,"/"+command);
  getServer().getPluginManager().callEvent(e);
  if(!e.isCancelled()&&e.getMessage().startsWith("/")&&e.getMessage().length()>1)
   getServer().dispatchCommand(p,e.getMessage().substring(1));
 }
 private List<ChestUI.Button> shopButtons(Wallet w){
  List<ChestUI.Button> buttons=new ArrayList<>();buttons.add(new ChestUI.Button(4,388,"§6Кошелёк: "+w.coins()+" NXCoins",null));
  buttons.add(new ChestUI.Button(10,276,"§6§lОружие",r->gear(r,"weapon"),"§7Уникальное оружие за NXCoins"));
  buttons.add(new ChestUI.Button(12,311,"§d§lБроня",r->gear(r,"armor"),"§7Донатные комплекты и доспехи"));
  buttons.add(new ChestUI.Button(14,373,"§b§lЗелья",r->gear(r,"potion"),"§7Особые зелья"));
  buttons.add(new ChestUI.Button(16,397,"§e§lГоловы",r->gear(r,"head"),"§7Головы и маски"));
  buttons.add(new ChestUI.Button(31,399,"§d§lТалисманы",r->gear(r,"talisman"),"§7Особые талисманы за NXCoins"));
  buttons.add(new ChestUI.Button(40,54,"§6Все донат-предметы",r->gear(r,""),"§7Открыть полный каталог снаряжения"));
  for(int i=0;i<GOODS.size();i++){Cosmetic item=GOODS.get(i);boolean owned=w.cosmetics().containsKey(item.sku());boolean claimed=Boolean.TRUE.equals(w.cosmetics().get(item.sku()));
   buttons.add(new ChestUI.Button(20+i*2,item.icon(),item.name(),r->{if(!owned)purchase(r,item);else if(!claimed)claim(r,item);else r.sendMessage("§eПредмет уже получен.");},owned?(claimed?"§aПолучено":"§aНажмите получить"):"§6Цена: "+item.price()+" NXCoins","§7Косметический предмет, без боевых бонусов"));
  }
  buttons.add(new ChestUI.Button(45,262,"§7Назад",r->wallet(r,"donate")));
  return buttons;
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
  if(c.getName().equals("caseadmin"))return cases.admin(s,a);
  if(c.getName().equals("donateadmin")){
   if(!s.hasPermission("nexora.donate.admin"))return true;
   if(a.length!=3||!Set.of("coins","keys").contains(a[1])){s.sendMessage("§e/donateadmin <ник> coins|keys <число>");return true;}
   Player target=getServer().getPlayerExact(a[0]);long v;
   try{v=Long.parseLong(a[2]);}catch(NumberFormatException e){v=0;}
   if(target==null||v<=0||v>10000){s.sendMessage("§cИгрок должен быть онлайн, число 1–10000.");return true;}
   final long amount=v;core.gameplay().grant(target.getUniqueId(),a[1].equals("coins")?amount:0,a[1].equals("keys")?amount:0).whenComplete((r,e)->main(()->{s.sendMessage(e==null?"§aНачислено.":"§cОшибка начисления.");if(e==null){target.sendMessage("§aПолучено "+amount+" "+a[1]);getLogger().info("GRANT "+s.getName()+" -> "+target.getName()+" "+a[1]+" "+amount);}}));return true;
  }
  if(!(s instanceof Player p)){s.sendMessage("Только игрок.");return true;}if(c.getName().equals("daily")){daily(p,a.length==1&&a[0].equalsIgnoreCase("claim"));return true;}if(c.getName().equals("cases")){cases.command(p,a);return true;}
  if(c.getName().equals("donshop")&&a.length==1&&Set.of("weapon","armor","potion","head","talisman").contains(a[0].toLowerCase(Locale.ROOT))){gear(p,a[0].toLowerCase(Locale.ROOT));return true;}
  wallet(p,c.getName());return true;
 }
 @Override public void onDisable(){active=false;if(cases!=null)cases.close();}
}
