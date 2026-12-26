package ru.nexora.gameplay.donorgear;

import cn.nukkit.Player;
import cn.nukkit.Server;
import cn.nukkit.item.Item;
import cn.nukkit.item.enchantment.Enchantment;
import cn.nukkit.nbt.NBTIO;
import cn.nukkit.nbt.tag.CompoundTag;
import java.util.*;

final class GearItems {
    static final String SKU="NXGearSku", SERIAL="NXGearSerial", SIGNATURE="NXGearSignature", SAVE_MARKER="NXGearTransfer";
    record Identity(GearCatalog.Product product,UUID serial){}
    private final GearSigner signer;
    GearItems(GearSigner signer){this.signer=Objects.requireNonNull(signer);}
    private static Item base(GearCatalog.Product p){
        Item item=Item.get(p.itemId(),p.meta(),1);
        if(item==null||item.isNull()||item.getCount()!=1||item.getId()!=p.itemId()||item.getDamage()!=p.meta())throw new IllegalStateException("Unsupported catalog item: "+p.sku());
        return item;
    }
    Item preview(GearCatalog.Product p){
        Item item=base(p);
        item.setCustomName(p.name());
        if(p.category()==GearCatalog.Category.WEAPON||p.category()==GearCatalog.Category.ARMOR){
            int enchant=p.category()==GearCatalog.Category.WEAPON?Enchantment.ID_DAMAGE_ALL:Enchantment.ID_PROTECTION_ALL;
            item.addEnchantment(Enchantment.getEnchantment(enchant).setLevel(p.nativeLevel()),Enchantment.getEnchantment(Enchantment.ID_DURABILITY).setLevel(3));
            if(item.getEnchantmentLevel(enchant)!=p.nativeLevel()||item.getEnchantmentLevel(Enchantment.ID_DURABILITY)!=3)throw new IllegalStateException("Native enchant failed: "+p.sku());
        }
        item.setLore(lore(p).toArray(String[]::new));return item;
    }
    Item create(GearCatalog.Product p,UUID serial){
        Item item=preview(p);
        CompoundTag tag=item.getOrCreateNamedTag();
        tag.putString(SKU,p.sku());tag.putString(SERIAL,serial.toString());tag.putString(SIGNATURE,signer.sign(p.sku(),serial));
        item.setNamedTag(tag);
        if(identity(item)==null)throw new IllegalStateException("Unable to validate issued item");
        return item;
    }
    List<String> lore(GearCatalog.Product p){
        List<String> l=new ArrayList<>();l.add("§7NEXORA • "+p.category().title);l.add("§f"+p.detail());
        switch(p.category()){
            case WEAPON -> {
                l.add("§7Острота "+p.nativeLevel()+" Minecraft • Прочность III");
                if(p.extension()>0){l.add("§dБонус NEXORA: до +"+fmt(p.extension()*1.25)+" урона §7(до защиты)");l.add("§7Бонус учитывает снижение урона целью.");}
                l.add("§7Используется в руке.");
            }
            case ARMOR -> {
                l.add("§7Защита "+p.nativeLevel()+" Minecraft • Прочность III");
                l.add("§dБонус NEXORA: −"+(p.extension()*2)+"% остаточного урона");
                l.add("§7Суммарный бонус брони ≤24%.");l.add("§7Наденьте предмет.");
            }
            case POTION -> {
                l.add("§7Одноразовое; выпейте вне защищённых зон.");
                for(var b:p.buffs())l.add("§dБонус NEXORA: "+b.label()+" • "+b.seconds()+" сек.");
                l.add("§7Доп. эффекты NEXORA не суммируются.");
            }
            case HEAD,TALISMAN -> {
                for(var b:p.buffs())l.add("§d"+b.label()+" • "+b.seconds()+" сек.");
                l.add("§7Общий откат игрока/предмета: "+p.cooldown()+" сек.");
                l.add("§7Вне PvP; эффекты не суммируются.");
                if(p.category()==GearCatalog.Category.HEAD)l.add("§7При установке блока магия может исчезнуть.");
            }
        }
        if(p.rune()!=null){
            var rune=p.rune();var buff=rune.buff();
            l.add("§5§l✦ Руна: §d"+rune.name());
            l.add("§7Условие: "+rune.trigger().label+" (урон ≥1)");
            l.add("§d"+buff.label()+" • "+buff.seconds()+" сек. "+(rune.target()?"цели":"себе"));
            l.add("§7Общий откат рун: "+rune.cooldown()+" сек.");
            l.add("§7Не складывается и не заменяет эффекты.");
        }
        if(!p.buffs().isEmpty()||p.category()==GearCatalog.Category.WEAPON||p.category()==GearCatalog.Category.ARMOR)
            l.add("§7Доп. эффекты отключены в защищённых зонах.");
        return List.copyOf(l);
    }
    private static String fmt(double n){return String.format(Locale.ROOT,"%.2f",n).replaceAll("\\.00$","").replaceAll("(\\.\\d)0$","$1");}
    Identity identity(Item item){
        if(item==null||item.isNull()||item.getCount()!=1||!item.hasCompoundTag())return null;
        try{
            CompoundTag tag=item.getNamedTag();
            if(!tag.contains(SKU)||!tag.contains(SERIAL)||!tag.contains(SIGNATURE))return null;
            String sku=tag.getString(SKU),raw=tag.getString(SERIAL);
            if(raw.length()!=36||sku.length()>30)return null;
            GearCatalog.Product p=GearCatalog.product(sku);if(p==null||!sku.equals(p.sku()))return null;
            UUID id=UUID.fromString(raw);if(!raw.equals(id.toString()))return null;
            if(!signer.verify(p.sku(),id,tag.getString(SIGNATURE)))return null;
            if(item.getId()!=p.itemId())return null;
            if(p.category()==GearCatalog.Category.WEAPON||p.category()==GearCatalog.Category.ARMOR){
                int expected=p.category()==GearCatalog.Category.WEAPON?Enchantment.ID_DAMAGE_ALL:Enchantment.ID_PROTECTION_ALL;
                if(item.getEnchantmentLevel(expected)!=p.nativeLevel())return null;
            }else if(item.getDamage()!=p.meta())return null;
            return new Identity(p,id);
        }catch(RuntimeException malformed){return null;}
    }
    /** A positive disk snapshot is proof of delivery. Missing proof is never a refund/retry. */
    boolean persistedDelivered(Server server,GearRepository.Order row){
        if(!server.savePlayerDataByUuid||row.marker().isEmpty())return false;
        CompoundTag stored=server.getOfflinePlayerData(row.owner(),false);
        if(stored==null||!row.marker().equals(stored.getString(SAVE_MARKER)))return false;
        int copies=0;
        for(CompoundTag t:stored.getList("Inventory",CompoundTag.class).getAll()){
            Identity id=identity(NBTIO.getItemHelper(t));
            if(id!=null&&id.serial().equals(row.id())&&id.product().sku().equals(row.sku()))copies++;
        }
        return copies==1;
    }
    /** Verify a synchronous save via unique marker + exact item bytes in the persisted main inventory. */
    boolean saveVerified(Player p,String marker,int slot,Item expected){
        return identity(expected)!=null&&saveSlotVerified(p,marker,slot,expected);
    }
    boolean saveSlotVerified(Player p,String marker,int slot,Item expected){
        if(!p.isOnline()||p.namedTag==null||!p.getServer().shouldSavePlayerData())return false;
        p.namedTag.putString(SAVE_MARKER,marker);
        p.save(false);
        Server server=p.getServer();
        CompoundTag stored=server.savePlayerDataByUuid?server.getOfflinePlayerData(p.getUniqueId(),false):server.getOfflinePlayerData(p.getName(),false);
        if(stored==null||!marker.equals(stored.getString(SAVE_MARKER)))return false;
        boolean seen=false;
        for(CompoundTag t:stored.getList("Inventory",CompoundTag.class).getAll()){
            if(t.getByte("Slot")!=slot+9)continue;
            if(seen)return false;seen=true;
            Item disk=NBTIO.getItemHelper(t);
            if(!disk.equalsExact(expected))return false;
        }
        return seen;
    }
}
