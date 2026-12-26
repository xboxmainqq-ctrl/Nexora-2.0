package ru.nexora.gameplay.hunt;

import java.util.*;

final class HuntCatalog {
    enum Species {
        ZOMBIE("Нежить",367,true,"EntityZombie","EntityHusk","EntityFrostbite"),
        SKELETON("Скелеты",352,true,"EntitySkeleton","EntityStray","EntityBogged","EntityParched"),
        SPIDER("Пауки",375,true,"EntitySpider","EntityCaveSpider"),
        CREEPER("Криперы",289,false,"EntityCreeper"),
        ENDER("Эндермены",368,true,"EntityEnderman","EntityEndermite"),
        WITCH("Ведьмы",373,true,"EntityWitch"),
        SLIME("Слизни",341,false,"EntitySlime"),
        NETHER("Стражи Ада",371,true,"EntityPiglin","EntityZombiePigman","EntityPiglinBrute","EntityWitherSkeleton","EntityHoglin","EntityZoglin","EntityMagmaCube"),
        BLAZE("Ифриты",369,true,"EntityBlaze"),
        GHAST("Гасты",370,false,"EntityGhast"),
        PHANTOM("Фантомы",410,false,"EntityPhantom"),
        DROWNED("Утопленники",367,true,"EntityDrowned");
        final String title;final int icon;final boolean canBeElite;final Set<String> classes;
        Species(String title,int icon,boolean elite,String... classes){this.title=title;this.icon=icon;this.canBeElite=elite;this.classes=Set.of(classes);}
        static Species match(String className) { for(var s:values())if(s.classes.contains(className))return s;return null; }
        static Species parse(String id) { try{return valueOf(id.toUpperCase(Locale.ROOT));}catch(RuntimeException e){return null;} }
    }
    record Contract(String id,String title,String task,int icon,Set<Species> species,boolean elitesOnly,int goal,int unlockXp,int minutes,long money,long coins,long keys,int experience){
        boolean matches(Species s,boolean elite){return (!elitesOnly||elite)&&(species.isEmpty()||species.contains(s));}
        String reward(){return "§6+"+money+" монет §8| §d+"+experience+" XP"+(coins>0?" §8| §b+"+coins+" NXCoins":"")+(keys>0?" §8| §e+"+keys+" кл.":"");}
    }
    static final List<Contract> CONTRACTS=List.of(
        new Contract("scout","Дозор","Победи 12 естественных монстров",267,Set.of(),false,12,0,90,90,0,0,30),
        new Contract("undead","Чистильщик","Победи 10 зомби, скелетов или утопленников",367,Set.of(Species.ZOMBIE,Species.SKELETON,Species.DROWNED),false,10,0,90,100,0,0,35),
        new Contract("caves","Подземный рейд","Победи 8 пауков или слизней",375,Set.of(Species.SPIDER,Species.SLIME),false,8,100,90,125,1,0,45),
        new Contract("night","Ночная охота","Победи 8 криперов, эндерменов, ведьм или фантомов",289,Set.of(Species.CREEPER,Species.ENDER,Species.WITCH,Species.PHANTOM),false,8,100,120,165,1,0,50),
        new Contract("nether","Огненный рубеж","Победи 10 адских стражей",369,Set.of(Species.NETHER,Species.BLAZE,Species.GHAST),false,10,300,120,200,1,0,70),
        new Contract("elite","Особо опасны","Победи 2 элитных монстра",276,Set.of(),true,2,300,180,250,2,1,100)
    );
    static final int DAILY_CONTRACT_LIMIT=3;
    static final int DAILY_KILL_XP_LIMIT=180;
    static final int MAX_XP=10_000_000;
    static final int[] RANK_XP={0,100,300,700,1400,2500};
    static final String[] RANK_NAMES={"Новобранец","Следопыт","Охотник","Ветеран","Мастер","Легенда"};
    static int rank(int xp){for(int i=RANK_XP.length-1;i>=0;i--)if(xp>=RANK_XP[i])return i;return 0;}
    static Contract contract(String id){return CONTRACTS.stream().filter(c->c.id.equals(id)).findFirst().orElse(null);}
    record Milestone(int target,long money,long coins,long keys,int xp){String reward(){return "§6+"+money+" монет §8| §d+"+xp+" XP"+(coins>0?" §8| §b+"+coins+" NXCoins":"")+(keys>0?" §8| §e+"+keys+" кл.":"");}}
    static final List<Milestone> MILESTONES=List.of(new Milestone(5,35,0,0,10),new Milestone(25,85,1,0,25),new Milestone(100,200,2,1,50));
}
