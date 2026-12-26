package ru.nexora.gameplay.donorgear;

import cn.nukkit.item.ItemID;
import cn.nukkit.item.ItemPotion;
import cn.nukkit.item.ItemSkull;
import cn.nukkit.potion.Effect;
import java.util.*;

final class GearCatalog {
    enum Category {
        WEAPON("Оружие",ItemID.DIAMOND_SWORD), ARMOR("Броня",ItemID.DIAMOND_CHESTPLATE),
        POTION("Зелья",ItemID.POTION), HEAD("Декоративные головы",ItemID.SKULL),
        TALISMAN("Талисманы",ItemID.NETHER_STAR);
        final String title;final int icon;
        Category(String title,int icon){this.title=title;this.icon=icon;}
        static Category parse(String raw){try{return valueOf(raw.toUpperCase(Locale.ROOT));}catch(RuntimeException e){return null;}}
    }
    record Buff(int id,int amplifier,int seconds,String label){}
    record Product(String sku,Category category,String name,int itemId,int meta,int tier,long cost,int cooldown,List<Buff> buffs,String detail){
        Product{
            Objects.requireNonNull(sku);Objects.requireNonNull(category);Objects.requireNonNull(name);Objects.requireNonNull(detail);
            buffs=List.copyOf(buffs);
            if(!sku.matches("[a-z0-9_]{2,30}")||itemId<1||meta<0||cost<=0||cost>10000||tier<0||tier>10)throw new IllegalArgumentException(sku);
            if((category==Category.TALISMAN||category==Category.HEAD)&&(cooldown<60||buffs.isEmpty()))throw new IllegalArgumentException(sku);
            if(category==Category.POTION&&(cooldown!=0||buffs.isEmpty()))throw new IllegalArgumentException(sku);
            if((category==Category.WEAPON||category==Category.ARMOR)&&(cooldown!=0||!buffs.isEmpty()))throw new IllegalArgumentException(sku);
        }
        int nativeLevel(){return category==Category.WEAPON?Math.min(5,tier):category==Category.ARMOR?Math.min(4,tier):0;}
        int extension(){return Math.max(0,tier-nativeLevel());}
    }
    private static Product weapon(String sku,String title,int itemId,int tier,long cost){
        return new Product(sku,Category.WEAPON,title,itemId,0,tier,cost,0,List.of(),"Острота "+tier+" (уровень NEXORA)");
    }
    private static Product armor(String sku,String title,int id,int tier,long cost){
        return new Product(sku,Category.ARMOR,title,id,0,tier,cost,0,List.of(),"Защита "+tier+" (уровень NEXORA)");
    }
    private static Product potion(String sku,String title,int meta,long cost,String detail,Buff... buffs){
        return new Product(sku,Category.POTION,title,ItemID.POTION,meta,0,cost,0,List.of(buffs),detail);
    }
    private static Product head(String sku,String title,int meta,long cost,int cooldown,Buff... buffs){
        return new Product(sku,Category.HEAD,title,ItemID.SKULL,meta,0,cost,cooldown,List.of(buffs),"Наденьте либо держите в руке и /donorgear activate.");
    }
    private static Product talisman(String sku,String title,int itemId,long cost,int cooldown,Buff... buffs){
        return new Product(sku,Category.TALISMAN,title,itemId,0,0,cost,cooldown,List.of(buffs),"Держите в руке и нажмите ПКМ или /donorgear activate.");
    }
    private static final List<Product> GOODS=List.of(
      weapon("sword5","§bКлинок следопыта",ItemID.DIAMOND_SWORD,5,160),
      weapon("sword7","§dКлинок Сумерек",ItemID.DIAMOND_SWORD,7,320),
      weapon("sword10","§6§lКлинок Бездны",ItemID.NETHERITE_SWORD,10,850),
      weapon("axe5","§bТопор следопыта",ItemID.DIAMOND_AXE,5,170),
      weapon("axe8","§dТопор Раскола",ItemID.DIAMOND_AXE,8,450),
      weapon("axe10","§6§lТопор Бездны",ItemID.NETHERITE_AXE,10,920),
      armor("helm5","§bШлем Дозора",ItemID.DIAMOND_HELMET,5,110),
      armor("chest5","§bПанцирь Дозора",ItemID.DIAMOND_CHESTPLATE,5,160),
      armor("legs5","§bПоножи Дозора",ItemID.DIAMOND_LEGGINGS,5,140),
      armor("boots5","§bСапоги Дозора",ItemID.DIAMOND_BOOTS,5,100),
      armor("helm6","§dШлем Сумерек",ItemID.DIAMOND_HELMET,6,195),
      armor("chest6","§dПанцирь Сумерек",ItemID.DIAMOND_CHESTPLATE,6,260),
      armor("legs6","§dПоножи Сумерек",ItemID.DIAMOND_LEGGINGS,6,225),
      armor("boots6","§dСапоги Сумерек",ItemID.DIAMOND_BOOTS,6,180),
      armor("helm8","§6Шлем Бездны",ItemID.NETHERITE_HELMET,8,430),
      armor("chest8","§6Панцирь Бездны",ItemID.NETHERITE_CHESTPLATE,8,550),
      armor("legs8","§6Поножи Бездны",ItemID.NETHERITE_LEGGINGS,8,490),
      armor("boots8","§6Сапоги Бездны",ItemID.NETHERITE_BOOTS,8,390),
      potion("heal2","§cЭликсир лечения",ItemPotion.INSTANT_HEALTH_II,22,"Мгновенное лечение II.",new Buff(Effect.REGENERATION,0,4,"Регенерация I")),
      potion("strength2","§cЭликсир ярости",ItemPotion.STRENGTH_II,34,"Сила II; стандартное действие Minecraft.",new Buff(Effect.SPEED,0,6,"Скорость I")),
      potion("speed2","§bЭликсир ветра",ItemPotion.SPEED_II,26,"Скорость II; стандартное действие Minecraft.",new Buff(Effect.HASTE,0,6,"Спешка I")),
      potion("regen2","§dЭликсир возрождения",ItemPotion.REGENERATION_II,30,"Регенерация II; стандартное действие Minecraft.",new Buff(Effect.DAMAGE_RESISTANCE,0,4,"Сопротивление I")),
      potion("fireres","§6Эликсир саламандры",ItemPotion.FIRE_RESISTANCE_LONG,20,"Огнестойкость (длительная).",new Buff(Effect.NIGHT_VISION,0,12,"Ночное зрение")),
      head("head_wither","§8Голова иссушителя",ItemSkull.WITHER_SKELETON_SKULL,85,150,new Buff(Effect.DAMAGE_RESISTANCE,0,6,"Сопротивление I")),
      head("head_dragon","§5Голова дракона",ItemSkull.DRAGON_HEAD,125,170,new Buff(Effect.FIRE_RESISTANCE,0,12,"Огнестойкость"),new Buff(Effect.SLOW_FALLING,0,8,"Плавное падение")),
      head("head_creeper","§aГолова крипера",ItemSkull.CREEPER_HEAD,45,140,new Buff(Effect.JUMP_BOOST,0,8,"Прыгучесть I"),new Buff(Effect.SPEED,0,6,"Скорость I")),
      head("head_zombie","§2Голова зомби",ItemSkull.ZOMBIE_HEAD,40,150,new Buff(Effect.REGENERATION,0,5,"Регенерация I")),
      head("head_skeleton","§fЧереп скелета",ItemSkull.SKELETON_SKULL,35,135,new Buff(Effect.NIGHT_VISION,0,12,"Ночное зрение"),new Buff(Effect.HASTE,0,6,"Спешка I")),
      talisman("talisman_wind","§bТалисман рассвета",ItemID.PRISMARINE_SHARD,290,75,
          new Buff(Effect.SPEED,0,12,"Скорость I"),new Buff(Effect.JUMP_BOOST,0,12,"Прыгучесть I")),
      talisman("talisman_miner","§6Талисман рудокопа",ItemID.AMETHYST_SHARD,380,100,
          new Buff(Effect.HASTE,1,18,"Спешка II"),new Buff(Effect.NIGHT_VISION,0,18,"Ночное зрение")),
      talisman("talisman_guard","§dТалисман стража",ItemID.NETHER_STAR,460,100,
          new Buff(Effect.DAMAGE_RESISTANCE,0,8,"Сопротивление I"),new Buff(Effect.FIRE_RESISTANCE,0,12,"Огнестойкость")),
      talisman("talisman_diver","§3Талисман глубин",ItemID.PRISMARINE_CRYSTALS,330,85,
          new Buff(Effect.WATER_BREATHING,0,18,"Подводное дыхание"),new Buff(Effect.NIGHT_VISION,0,18,"Ночное зрение"))
    );
    private static final Map<String,Product> INDEX;
    static {Map<String,Product> map=new LinkedHashMap<>();for(Product p:GOODS)if(map.put(p.sku,p)!=null)throw new IllegalStateException("Duplicate SKU");INDEX=Map.copyOf(map);}
    static List<Product> products(){return GOODS;}
    static Product product(String raw){return raw==null?null:INDEX.get(raw.toLowerCase(Locale.ROOT));}
    static List<Product> products(Category category){return GOODS.stream().filter(p->p.category==category).toList();}
    static double weaponExtra(Product p,double nativeDamage,double finalDamage){
        if(p==null||p.category()!=Category.WEAPON||!Double.isFinite(nativeDamage)||!Double.isFinite(finalDamage)||nativeDamage<=0||finalDamage<=0)return 0;
        return p.extension()*1.25*Math.min(1,finalDamage/nativeDamage);
    }
    static double armorExtra(int totalExtraLevels,double finalDamage){
        if(totalExtraLevels<=0||!Double.isFinite(finalDamage)||finalDamage<=0)return 0;
        return finalDamage*Math.min(0.24,totalExtraLevels*0.02);
    }
}
