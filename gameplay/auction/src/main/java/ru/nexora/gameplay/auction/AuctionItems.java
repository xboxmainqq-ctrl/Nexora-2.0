package ru.nexora.gameplay.auction;

import cn.nukkit.Player;
import cn.nukkit.Server;
import cn.nukkit.item.Item;
import cn.nukkit.nbt.NBTIO;
import cn.nukkit.nbt.tag.CompoundTag;
import java.io.IOException;
import java.util.Locale;
import java.util.Set;
import java.util.List;
import java.util.ArrayList;

final class AuctionItems {
    static final String MARKER="NXAuctionTransfer";
    private static final Set<String> ALLOWED_TAGS=Set.of("ench","display","RepairCost","Unbreakable","Damage","CustomColor","map_uuid","map_name_index","map_display_players","Potion","Fireworks","FireworksItem","Explosion","Patterns","BlockEntityTag","CanPlaceOn","CanDestroy","customColor");
    /** Preserve NBT exactly, but never let UI/control icons, containers, or plugin-bound items enter the market. */
    static byte[] encode(Item item)throws IOException{
        if(item==null||item.isNull()||item.getCount()<1||item.getCount()>64||item.getCount()>item.getMaxStackSize())throw new IOException("Недопустимый размер стопки.");
        String id=item.getNamespaceId().toLowerCase(Locale.ROOT);
        if(!id.startsWith("minecraft:")||id.contains("shulker_box")||id.contains("bundle")||id.contains("command_block")||id.contains("structure_")||id.contains("bedrock")||id.contains("barrier")||id.contains("jigsaw")||id.contains("light_block")||id.endsWith(":allow")||id.endsWith(":deny")||id.contains("border_block")||id.contains("spawner"))
            throw new IOException("Этот предмет нельзя выставить.");
        if(item.hasCompoundTag()){
            CompoundTag tag=item.getNamedTag();
            for(String key:tag.getTags().keySet())if(!ALLOWED_TAGS.contains(key))throw new IOException("Предмет привязан к плагину или содержит нестандартные данные.");
            if(tag.contains("BlockEntityTag"))throw new IOException("Контейнеры с данными не поддерживаются.");
        }
        byte[] raw=NBTIO.write(NBTIO.putItemHelper(item));
        if(raw.length>32768)throw new IOException("Слишком большие данные предмета.");
        Item copy=decode(raw);
        if(!item.equalsExact(copy))throw new IOException("Не удалось точно сохранить предмет.");
        return raw;
    }
    static Item decode(byte[] raw)throws IOException{
        if(raw==null||raw.length<1||raw.length>32768)throw new IOException("Invalid item bytes");
        Item item=NBTIO.getItemHelper(NBTIO.read(raw));
        if(item==null||item.isNull()||item.getCount()<1||item.getCount()>64)throw new IOException("Invalid stored item");
        return item;
    }
    static String safeText(String value,int max){
        if(value==null)return "Предмет";
        String s=value.replaceAll("§.","").replace("§","").replaceAll("[\\p{Cntrl}\\p{Cf}]","").strip();
        return s.isBlank()?"Предмет":s.substring(0,Math.min(max,s.length()));
    }
    static List<String> details(Item item){
        List<String> result=new ArrayList<>();
        result.add("§7Тип: §f"+safeText(item.getNamespaceId(),100));
        if(item.getMaxDurability()>0)result.add("§7Прочность: §f"+Math.max(0,item.getMaxDurability()-item.getDamage())+"/"+item.getMaxDurability());
        else if(item.getDamage()!=0)result.add("§7Вариант: §f"+item.getDamage());
        for(var enchant:item.getEnchantments()){
            if(result.size()>=8)break;
            if(enchant!=null)result.add("§b"+safeText(enchant.getName(),80)+" "+enchant.getLevel());
        }
        return result;
    }
    static int icon(Item item){int id=item.getId();return id>0&&id<1000?id:339;}
    /** A unique marker prevents falsely accepting an old on-disk snapshot if Nukkit swallowed a save error. */
    static boolean saveVerified(Player p,String marker,int slot,Item expected){
        if(!p.isOnline()||p.namedTag==null||!p.getServer().shouldSavePlayerData())return false;
        p.namedTag.putString(MARKER,marker);
        p.save(false);
        Server server=p.getServer();
        CompoundTag stored=server.savePlayerDataByUuid?server.getOfflinePlayerData(p.getUniqueId(),false):server.getOfflinePlayerData(p.getName(),false);
        if(stored==null||!marker.equals(stored.getString(MARKER)))return false;
        boolean seen=false;
        for(CompoundTag t:stored.getList("Inventory",CompoundTag.class).getAll()){
            if(t.getByte("Slot")!=slot+9)continue;
            if(seen)return false;seen=true;
            Item disk=NBTIO.getItemHelper(t);
            if(expected.isNull()? !disk.isNull() : !disk.equalsExact(expected))return false;
        }
        return seen;
    }
}
