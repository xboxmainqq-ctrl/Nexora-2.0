package ru.nexora.players.model;

import java.util.List;
import java.util.Map;

/** Immutable rank metadata shared by chat, commands and gameplay permission checks. */
public record RankDefinition(String key, String displayName, String prefix, String color,
                             boolean administrative, int homes, List<String> permissions) {
    public RankDefinition {
        permissions = List.copyOf(permissions);
    }

    /**
     * Each badge is a four-glyph strip (128px wide in the Bedrock atlas).
     * This gives the rank label enough room to stay crisp and readable.
     */
    private static String badge(int firstCodePoint) {
        StringBuilder result = new StringBuilder(4);
        for (int offset = 0; offset < 4; offset++) {
            result.appendCodePoint(firstCodePoint + offset);
        }
        return result.toString();
    }

    private static RankDefinition donor(String key, String color, int homes, int firstGlyph, String... perks) {
        return new RankDefinition(key, key, badge(firstGlyph), color, false, homes, List.of(perks));
    }

    private static RankDefinition staff(String key, String color, int firstGlyph, String... perms) {
        return new RankDefinition(key, key, badge(firstGlyph), color, true, 0, List.of(perms));
    }

    /** Plain-text alternative used when the Bedrock glyph resource pack is unavailable. */
    public String chatFallback() {
        if (key.equals("default")) return prefix;
        return color + "[" + displayName + "]";
    }

    private static final Map<String, RankDefinition> RANKS = Map.ofEntries(
        Map.entry("default", new RankDefinition("default","Игрок","§7[Игрок]","§7",false,1,List.of())),
        Map.entry("vip", donor("VIP","§a",2,0xE200,"nexora.perk.hat")),
        Map.entry("premium", donor("PREMIUM","§b",3,0xE204,"nexora.perk.hat","nexora.perk.feed")),
        Map.entry("hero", donor("HERO","§e",4,0xE208,"nexora.perk.hat","nexora.perk.feed","nexora.perk.workbench")),
        Map.entry("elite", donor("ELITE","§d",5,0xE20C,"nexora.perk.enderchest","nexora.perk.workbench")),
        Map.entry("overlord", donor("OVERLORD","§6",7,0xE210,"nexora.perk.enderchest","nexora.perk.anvil")),
        Map.entry("legend", donor("LEGEND","§c",8,0xE214,"nexora.perk.enderchest","nexora.perk.anvil","nexora.perk.kit")),
        Map.entry("phantom", donor("PHANTOM","§5",10,0xE218,"nexora.perk.repair","nexora.perk.enderchest")),
        Map.entry("titan", donor("TITAN","§3",12,0xE21C,"nexora.perk.repair","nexora.perk.anvil")),
        Map.entry("divine", donor("DIVINE","§b",15,0xE220,"nexora.perk.repair","nexora.perk.workbench")),
        Map.entry("nexus", donor("NEXUS","§6",20,0xE224,"nexora.perk.repair","nexora.perk.anvil","nexora.perk.kit")),
        Map.entry("helper", staff("HELPER","§a",0xE228,"nexora.staff.chat","nexora.staff.mute")),
        Map.entry("builder", staff("BUILDER","§2",0xE22C,"nexora.staff.build")),
        Map.entry("moderator", staff("MODERATOR","§9",0xE230,"nexora.staff.mute","nexora.staff.kick","nexora.staff.reports")),
        Map.entry("srmoderator", staff("SR.MODERATOR","§9",0xE234,"nexora.staff.mute","nexora.staff.kick","nexora.staff.ban.temp","nexora.staff.reports")),
        Map.entry("admin", staff("ADMIN","§c",0xE238,"nexora.staff.*")),
        Map.entry("sradmin", staff("SR.ADMIN","§4",0xE23C,"nexora.staff.*","nexora.system.manage")),
        Map.entry("developer", staff("DEVELOPER","§b",0xE240,"nexora.dev.*")),
        Map.entry("curator", staff("CURATOR","§d",0xE244,"nexora.staff.*","nexora.staff.manage")),
        Map.entry("owner", staff("OWNER","§6",0xE248,"nexora.*"))
    );

    public static RankDefinition get(String key) {
        return key == null ? RANKS.get("default") : RANKS.getOrDefault(key.toLowerCase(java.util.Locale.ROOT), RANKS.get("default"));
    }

    public static boolean exists(String key) {
        return key != null && RANKS.containsKey(key.toLowerCase(java.util.Locale.ROOT));
    }

    public static Map<String, RankDefinition> all() {
        return RANKS;
    }
}
