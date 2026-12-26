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
    if(mode.equals("cases")){ui.open(q,"§5✦ NEXORA • КЕЙСЫ",List.of(
       new ChestUI.Button(4,339,"§eКлючи: "+w.keys(),null,"§7Ключи за игру, без покупки за реальные деньги"),
       new ChestUI.Button(20,54,"§aКлассический • 1 ключ",r->confirmCase(r,CaseType.CLASSIC),"§7Монеты, NXCoins и ранги","§f50% 100 монет • 25% 15 NXCoins","§f15% 300 монет • 7% VIP 7д","§f2% PREMIUM 7д • 1% HERO 7д"),
       new ChestUI.Button(22,130,"§6Сокровищница • 2 ключа",r->confirmCase(r,CaseType.TREASURY),"§f60% 250 монет","§f30% 500 монет","§f10% 1000 монет"),
       new ChestUI.Button(24,138,"§dПривилегии • 4 ключа",r->confirmCase(r,CaseType.PRIVILEGE),"§f50% 30 NXCoins","§f30% VIP 7д • 15% PREMIUM 7д","§f5% HERO 7д"),
       new ChestUI.Button(30,340,"§bИстория наград",this::caseHistory,"§7Последние 10 призов"),
       new ChestUI.Button(32,296,"§aПолучить ключи",r->getServer().dispatchCommand(r,"farmer"),"§7Фермерские задания"),
       new ChestUI.Button(40,276,"§cКонтракты охотника",r->getServer().dispatchCommand(r,"hunt")),
       new ChestUI.Button(45,262,"§7Назад",r->wallet(r,"donate"))));return;}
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
 private String caseName(CaseType type){return switch(type){case CLASSIC->"Классический";case TREASURY->"Сокровищница";case PRIVILEGE->"Привилегии";};}
 private void confirmCase(Player p,CaseType type){
  ui.open(p,"§5✦ ПОДТВЕРЖДЕНИЕ",List.of(
   new ChestUI.Button(13,130,"§d"+caseName(type),null,"§7Цена: "+type.cost+" игровых ключей","§7Награда начисляется сразу"),
   new ChestUI.Button(21,133,"§aОткрыть",q->openCase(q,type),"§7Списать ключи один раз"),
   new ChestUI.Button(23,152,"§cОтмена",q->wallet(q,"cases"))));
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
  UUID id=p.getUniqueId();if(!busy.add(id))return;
  core.gameplay().openCase(id,type).whenComplete((r,error)->main(()->{
    busy.remove(id);getServer().getPlayer(id).ifPresent(q->{
      if(error!=null){q.sendMessage("§cНе хватает ключей ("+type.cost+") или профиль недоступен.");return;}
      core.refreshGameplayProfile(q);
      ui.open(q,"§d✦ ВАША НАГРАДА",List.of(new ChestUI.Button(22,264,"§a"+r.message(),null,"§7Награда уже начислена"),new ChestUI.Button(45,262,"§7К кейсам",v->wallet(v,"cases"))));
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
  if(c.getName().equals("donateadmin")){
   if(!s.hasPermission("nexora.donate.admin"))return true;
   if(a.length!=3||!Set.of("coins","keys").contains(a[1])){s.sendMessage("§e/donateadmin <ник> coins|keys <число>");return true;}
   Player target=getServer().getPlayerExact(a[0]);long v;
   try{v=Long.parseLong(a[2]);}catch(NumberFormatException e){v=0;}
   if(target==null||v<=0||v>10000){s.sendMessage("§cИгрок должен быть онлайн, число 1–10000.");return true;}
   final long amount=v;core.gameplay().grant(target.getUniqueId(),a[1].equals("coins")?amount:0,a[1].equals("keys")?amount:0).whenComplete((r,e)->main(()->{s.sendMessage(e==null?"§aНачислено.":"§cОшибка начисления.");if(e==null){target.sendMessage("§aПолучено "+amount+" "+a[1]);getLogger().info("GRANT "+s.getName()+" -> "+target.getName()+" "+a[1]+" "+amount);}}));return true;
  }
  if(!(s instanceof Player p)){s.sendMessage("Только игрок.");return true;}if(c.getName().equals("daily")){daily(p,a.length==1&&a[0].equalsIgnoreCase("claim"));return true;}wallet(p,c.getName());return true;
 }
 @Override public void onDisable(){active=false;}
}
