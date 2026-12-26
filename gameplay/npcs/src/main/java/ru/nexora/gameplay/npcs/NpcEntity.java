package ru.nexora.gameplay.npcs;

import cn.nukkit.Player;
import cn.nukkit.entity.Entity;
import cn.nukkit.entity.EntityHuman;
import cn.nukkit.entity.EntityInteractable;
import cn.nukkit.event.entity.EntityDamageByEntityEvent;
import cn.nukkit.event.entity.EntityDamageEvent;
import cn.nukkit.item.Item;
import cn.nukkit.level.format.FullChunk;
import cn.nukkit.math.Vector3;
import cn.nukkit.nbt.tag.CompoundTag;

/** Actual player-shaped NPC (AddPlayer entity/skin packets), never a player or editable vanilla NPC. */
public final class NpcEntity extends EntityHuman implements EntityInteractable {
    private final NpcPlugin plugin;
    private final Station station;

    NpcEntity(FullChunk chunk,CompoundTag nbt,NpcPlugin plugin,Station station){
        super(chunk,nbt);
        this.plugin=plugin;this.station=station;
        setNameTag(station.label());
        setNameTagVisible(true);setNameTagAlwaysVisible(true);setScoreTag(station.hint());
        setImmobile(true);setCanBeSavedWithChunk(false);
        setDataFlag(DATA_FLAGS,DATA_FLAG_GRAVITY,false);
        setDataFlag(DATA_FLAGS,DATA_FLAG_HAS_COLLISION,false);
        // Decorative props are NPC-owned displays, never given/dropped to players.
        int prop=switch(station.id()){
            case "hunt" -> 267; case "shop" -> 388; case "sell" -> 266;
            case "quests" -> 340; case "daily" -> 347; case "farm" -> 296;
            case "cases" -> 130; case "donate" -> 264; case "kits", "gift" -> 54;
            case "auction" -> 388; case "dungeon" -> 276; case "arena" -> 399; case "menu" -> 399; case "random" -> 368; default -> 345;
        };
        getInventory().setItemInHand(Item.get(prop));
    }
    Station station(){return station;}
    @Override public boolean canBeSavedWithChunk(){return false;}
    @Override public Item[] getDrops(){return new Item[0];}
    @Override public boolean canCollideWith(Entity e){return false;}
    @Override public boolean canBeFollowed(){return false;}
    @Override public String getInteractButtonText(){return "action.interact.talk";}
    @Override public boolean canDoInteraction(){return !isClosed();}
    @Override public boolean onInteract(Player p,Item item,Vector3 clicked){
        if(plugin!=null)plugin.open(p,this);
        // Nukkit consumes or damages held items if this method returns true.
        return false;
    }
    @Override public boolean attack(EntityDamageEvent source){
        // Touch clients may produce an attack instead of interact; still never hurt or consume tools.
        if(!source.isCancelled()&&source.getCause()==EntityDamageEvent.DamageCause.ENTITY_ATTACK&&
            source instanceof EntityDamageByEntityEvent event&&event.getDamager() instanceof Player p&&plugin!=null)
            plugin.open(p,this);
        source.setCancelled(true);return false;
    }
    @Override public boolean onUpdate(int currentTick){
        // This entity is a fixed display; no AI, physics, drops, or per-tick scanning.
        return false;
    }
}
