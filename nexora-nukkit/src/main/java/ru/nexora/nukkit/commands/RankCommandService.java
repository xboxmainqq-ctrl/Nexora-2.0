package ru.nexora.nukkit.commands;

import cn.nukkit.Player;
import cn.nukkit.command.CommandSender;
import cn.nukkit.plugin.PluginBase;
import ru.nexora.nukkit.RankService;
import ru.nexora.players.model.RankDefinition;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.stream.Collectors;

/** Rank commands. Staff ranks can only be assigned by console or the OWNER rank. */
public final class RankCommandService {
    private final PluginBase plugin;
    private final RankService ranks;

    public RankCommandService(PluginBase plugin, RankService ranks) {
        this.plugin = plugin;
        this.ranks = ranks;
    }

    public boolean handle(CommandSender sender, String command, String[] args) {
        switch (command.toLowerCase(Locale.ROOT)) {
            case "ranks" -> {
                String donorRanks = RankDefinition.all().values().stream()
                        .filter(rank -> !rank.administrative() && !rank.key().equals("default"))
                        .map(rank -> rank.color() + rank.displayName())
                        .collect(Collectors.joining(" §7| "));
                sender.sendMessage("§6ДОНАТНЫЕ ПРИВИЛЕГИИ");
                sender.sendMessage(donorRanks);
                return true;
            }
            case "staffranks" -> {
                String staffRanks = RankDefinition.all().values().stream()
                        .filter(RankDefinition::administrative)
                        .map(rank -> rank.color() + rank.displayName())
                        .collect(Collectors.joining(" §7| "));
                sender.sendMessage("§cАДМИНИСТРАТИВНЫЕ РАНГИ");
                sender.sendMessage(staffRanks);
                return true;
            }
            case "rank" -> {
                if (args.length == 0 && sender instanceof Player player) {
                    RankDefinition rank = ranks.rank(player.getUniqueId());
                    sender.sendMessage("§eВаша привилегия: " + rank.color() + rank.displayName());
                    return true;
                }
                sender.sendMessage("§cИспользование: /rank");
                return true;
            }
            case "setrank" -> {
                if (args.length < 2 || args.length > 3) {
                    sender.sendMessage("§cИспользование: /setrank <игрок> <ранг> [дни]");
                    return true;
                }
                if (!canManage(sender)) {
                    sender.sendMessage("§cНедостаточно прав.");
                    return true;
                }
                String key = args[1].toLowerCase(Locale.ROOT);
                if (!RankDefinition.exists(key)) {
                    sender.sendMessage("§cТакого ранга нет. /ranks — донат, /staffranks — персонал.");
                    return true;
                }
                RankDefinition targetRank = RankDefinition.get(key);
                if (targetRank.administrative() && !isOwner(sender)) {
                    sender.sendMessage("§cАдминистративные ранги может выдавать только OWNER или консоль.");
                    return true;
                }
                Player target = findOnline(args[0]);
                if (target == null) {
                    sender.sendMessage("§cИгрок должен быть онлайн.");
                    return true;
                }
                Instant expiry = null;
                if (args.length == 3) {
                    try {
                        long days = Long.parseLong(args[2]);
                        if (days < 1 || days > 3650) throw new NumberFormatException();
                        expiry = Instant.now().plus(days, ChronoUnit.DAYS);
                    } catch (NumberFormatException exception) {
                        sender.sendMessage("§cСрок должен быть от 1 до 3650 дней.");
                        return true;
                    }
                }
                String issuer = sender instanceof Player p ? p.getName() : "CONSOLE";
                ranks.assign(target.getUniqueId(), key, expiry, issuer, error -> {
                    if (error != null) sender.sendMessage("§cНе удалось сохранить ранг.");
                    else sender.sendMessage("§aРанг " + targetRank.color() + targetRank.displayName()
                            + " §aвыдан игроку §f" + target.getName() + ".");
                });
                return true;
            }
            case "delrank" -> {
                if (args.length != 1) {
                    sender.sendMessage("§cИспользование: /delrank <игрок>");
                    return true;
                }
                if (!canManage(sender)) {
                    sender.sendMessage("§cНедостаточно прав.");
                    return true;
                }
                Player target = findOnline(args[0]);
                if (target == null) {
                    sender.sendMessage("§cИгрок должен быть онлайн.");
                    return true;
                }
                if (ranks.rank(target.getUniqueId()).administrative() && !isOwner(sender)) {
                    sender.sendMessage("§cСнимать административные ранги может только OWNER или консоль.");
                    return true;
                }
                ranks.remove(target.getUniqueId(), error -> sender.sendMessage(error == null
                        ? "§aПривилегия игрока " + target.getName() + " снята."
                        : "§cНе удалось снять привилегию."));
                return true;
            }
            default -> {
                return false;
            }
        }
    }

    private Player findOnline(String name) {
        return plugin.getServer().getOnlinePlayers().values().stream()
                .filter(player -> player.getName().equalsIgnoreCase(name))
                .findFirst().orElse(null);
    }

    private boolean canManage(CommandSender sender) {
        return !(sender instanceof Player) || sender.hasPermission("nexora.rank.manage");
    }

    private boolean isOwner(CommandSender sender) {
        return !(sender instanceof Player p) || ranks.rank(p.getUniqueId()).key().equals("owner");
    }
}
