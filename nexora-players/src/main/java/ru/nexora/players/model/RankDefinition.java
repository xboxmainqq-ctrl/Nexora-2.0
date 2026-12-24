package ru.nexora.players.model;

import java.util.List;
import java.util.Map;

/** Immutable rank metadata shared by chat, commands and gameplay permission checks. */
public record RankDefinition(String key, String displayName, String prefix, String color,
                             boolean administrative, int homes, List<String> permissions) {
    public RankDefinition {
        permissions = List.copyOf(permissions);
    }

    private static RankDefinition donor(String key, String color, int homes, String... perks) {
        return new RankDefinition(key, key, "[" + key + "]", color, false, homes, List.of(perks));
    }
    private static RankDefinition staff(String key, String color, String... perms) {
        return new RankDefinition(key, key, "[" + key + "]", color, true, 0, List.of(perms));
    }

    private static final Map<String, RankDefinition> RANKS = Map.ofEntries(
        Map.entry("default", new RankDefinition("default","Игрок","[Игрок]","§7",false,1,List.of())),
        Map.entry("vip", donor("VIP","§a",2,"nexora.perk.hat")),
        Map.entry("premium", donor("PREMIUM","§b",3,"nexora.perk.hat","nexora.perk.feed")),
        Map.entry("hero", donor("HERO","§e",4,"nexora.perk.hat","nexora.perk.feed","nexora.perk.workbench")),
        Map.entry("elite", donor("ELITE","§d",5,"nexora.perk.enderchest","nexora.perk.workbench")),
        Map.entry("overlord", donor("OVERLORD","§6",7,"nexora.perk.enderchest","nexora.perk.anvil")),
        Map.entry("legend", donor("LEGEND","§c",8,"nexora.perk.enderchest","nexora.perk.anvil","nexora.perk.kit")),
        Map.entry("phantom", donor("PHANTOM","§5",10,"nexora.perk.repair","nexora.perk.enderchest")),
        Map.entry("titan", donor("TITAN","§3",12,"nexora.perk.repair","nexora.perk.anvil")),
        Map.entry("divine", donor("DIVINE","§b",15,"nexora.perk.repair","nexora.perk.workbench")),
        Map.entry("nexus", donor("NEXUS","§6",20,"nexora.perk.repair","nexora.perk.anvil","nexora.perk.kit")),
        Map.entry("helper", staff("HELPER","§a","nexora.staff.chat","nexora.staff.mute")),
        Map.entry("builder", staff("BUILDER","§2","nexora.staff.build")),
        Map.entry("moderator", staff("MODERATOR","§9","nexora.staff.mute","nexora.staff.kick","nexora.staff.reports")),
        Map.entry("srmoderator", staff("SR.MODERATOR","§9","nexora.staff.mute","nexora.staff.kick","nexora.staff.ban.temp","nexora.staff.reports")),
        Map.entry("admin", staff("ADMIN","§c","nexora.staff.*")),
        Map.entry("sradmin", staff("SR.ADMIN","§4","nexora.staff.*","nexora.system.manage")),
        Map.entry("developer", staff("DEVELOPER","§b","nexora.dev.*")),
        Map.entry("curator", staff("CURATOR","§d","nexora.staff.*","nexora.staff.manage")),
        Map.entry("owner", staff("OWNER","§6","nexora.*"))
    );

    public static RankDefinition get(String key) {
        return key == null ? RANKS.get("default") : RANKS.getOrDefault(key.toLowerCase(), RANKS.get("default"));
    }
    public static boolean exists(String key) { return key != null && RANKS.containsKey(key.toLowerCase()); }
    public static Map<String, RankDefinition> all() { return RANKS; }
}
