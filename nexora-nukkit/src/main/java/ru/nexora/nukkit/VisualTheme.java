package ru.nexora.nukkit;

import cn.nukkit.Player;
import cn.nukkit.network.protocol.ProtocolInfo;
import java.util.UUID;

/** NEXORA visual language. Private-use glyphs are optional; labels remain readable without them. */
public final class VisualTheme {
    public static final UUID PACK_ID=UUID.fromString("5721de12-c04e-4d61-b954-dcf3bcbdffe8");
    public static final String BRAND="§5§lNEX§d§lORA§r";
    public static final String ACCENT="§6";
    private VisualTheme(){}
    public static boolean packLoaded(Player p){
        if(p.protocol<ProtocolInfo.v1_20_0)return false;
        for(var pack:p.getServer().getResourcePackManager().getResourceStack(p.getGameVersion())){
            if(PACK_ID.equals(pack.getPackId()))return true;
        }
        return false;
    }
    public static String icon(boolean rich,int index){
        if(index<0||index>31)throw new IllegalArgumentException("Invalid NEXORA icon");
        return rich?"§f"+(char)(0xE300+index)+"§r ":"";
    }
    public static String zone(String world){
        return switch(world){
            case "nexora_hub" -> "§dЦитадель";
            case "nexora_dungeon" -> "§5Крипта";
            case "nexora_event_arena" -> "§6Арена";
            default -> "§aВыживание";
        };
    }
    public static String clean(String title){
        return title.replaceAll("§[0-9a-fk-orA-FK-OR]","").replace("✦","").replaceAll("[\\uE300-\\uE31F]","").trim();
    }
}
