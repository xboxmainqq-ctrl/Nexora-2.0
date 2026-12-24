package ru.nexora.nukkit.commands;

import cn.nukkit.Player;
import cn.nukkit.command.CommandSender;
import cn.nukkit.level.Level;
import cn.nukkit.level.Location;
import ru.nexora.nukkit.NexoraPlugin;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public final class ServerCommandService {
    private static final String PREFIX = "§6NEXORA §8» §r";
    private final NexoraPlugin plugin;
    private final SpawnStorage spawnStorage;
    private final Path rulesFile;
    private final Map<UUID, UUID> lastMessaged = new HashMap<>();

    public ServerCommandService(NexoraPlugin plugin, Path dataDirectory) throws IOException {
        this.plugin = plugin;
        this.spawnStorage = new SpawnStorage(dataDirectory);
        this.rulesFile = dataDirectory.resolve("rules.txt");
        if (!Files.exists(rulesFile)) {
            Files.writeString(rulesFile, String.join(System.lineSeparator(),
                    "§e1. Запрещено использовать читы и стороннее ПО.",
                    "§e2. Запрещены оскорбления, спам и реклама.",
                    "§e3. Запрещено использование багов и дюпов.",
                    "§e4. Соблюдайте правила честной игры.",
                    "§7Незнание правил не освобождает от ответственности."));
        }
        spawnStorage.load();
    }

    public boolean handle(CommandSender sender, String commandName, String label, String[] args) {
        String name = commandName.toLowerCase(java.util.Locale.ROOT);
        String used = label.toLowerCase(java.util.Locale.ROOT);
        if (name.equals("spawn") || used.equals("spawn") || used.equals("hub")) return spawn(sender, args);
        if (name.equals("setspawn") || used.equals("setspawn")) return setSpawn(sender, args);
        if (name.equals("delspawn") || used.equals("delspawn")) return deleteSpawn(sender, args);
        if (name.equals("msg") || name.equals("tell") || name.equals("w")
                || used.equals("msg") || used.equals("tell") || used.equals("w")) return message(sender, args);
        if (name.equals("reply") || name.equals("r") || used.equals("reply") || used.equals("r")) return reply(sender, args);
        if (name.equals("online") || name.equals("list") || used.equals("online") || used.equals("list")) return online(sender, args);
        if (name.equals("ping") || used.equals("ping")) return ping(sender, args);
        if (name.equals("rules") || used.equals("rules")) return rules(sender, args);
        if (name.equals("help") || name.equals("nexora") || used.equals("help") || used.equals("nexora")) return help(sender, args);
        return false;
    }

    private boolean spawn(CommandSender sender, String[] args) {
        if (!noArgs(sender, args)) return true;
        if (!(sender instanceof Player player)) { sender.sendMessage(PREFIX + "§cТолько для игроков."); return true; }
        try {
            SpawnData data = spawnStorage.load().orElse(null);
            if (data == null) { player.sendMessage(PREFIX + "§cТочка спавна ещё не установлена."); return true; }
            Level level = plugin.getServer().getLevelByName(data.world());
            if (level == null) { player.sendMessage(PREFIX + "§cМир спавна не загружен: §f" + data.world()); return true; }
            Location target = new Location(data.x(), data.y(), data.z(), data.yaw(), data.pitch(), level);
            player.sendMessage(player.teleport(target, null)
                    ? PREFIX + "§aВы телепортированы на спавн."
                    : PREFIX + "§cНе удалось телепортироваться на спавн.");
        } catch (IOException ex) {
            plugin.getLogger().error("Could not read spawn", ex);
            player.sendMessage(PREFIX + "§cОшибка чтения точки спавна.");
        }
        return true;
    }

    private boolean setSpawn(CommandSender sender, String[] args) {
        if (!noArgs(sender, args)) return true;
        if (!sender.hasPermission("nexora.command.setspawn")) { sender.sendMessage(PREFIX + "§cНедостаточно прав."); return true; }
        if (!(sender instanceof Player player)) { sender.sendMessage(PREFIX + "§cВыполните команду в игре."); return true; }
        Location loc = player.getLocation();
        try {
            spawnStorage.save(new SpawnData(loc.getLevel().getFolderName(), loc.x, loc.y, loc.z,
                    (float) loc.yaw, (float) loc.pitch));
            player.sendMessage(PREFIX + "§aТочка спавна сохранена.");
        } catch (IOException | IllegalArgumentException ex) {
            plugin.getLogger().error("Could not save spawn", ex);
            player.sendMessage(PREFIX + "§cНе удалось сохранить точку спавна.");
        }
        return true;
    }

    private boolean deleteSpawn(CommandSender sender, String[] args) {
        if (!noArgs(sender, args)) return true;
        if (!sender.hasPermission("nexora.command.delspawn")) { sender.sendMessage(PREFIX + "§cНедостаточно прав."); return true; }
        try {
            spawnStorage.clear();
            sender.sendMessage(PREFIX + "§aТочка спавна удалена.");
        } catch (IOException ex) {
            plugin.getLogger().error("Could not delete spawn", ex);
            sender.sendMessage(PREFIX + "§cНе удалось удалить точку спавна.");
        }
        return true;
    }

    private boolean message(CommandSender sender, String[] args) {
        if (args.length < 2) { sender.sendMessage(PREFIX + "§cИспользование: /msg <игрок> <сообщение>"); return true; }
        if (!(sender instanceof Player player)) { sender.sendMessage(PREFIX + "§cТолько игроки могут отправлять личные сообщения."); return true; }
        Player target = findOnline(args[0]);
        if (target == null) { player.sendMessage(PREFIX + "§cИгрок не найден или не в сети."); return true; }
        String text = join(args, 1);
        player.sendMessage("§d[Вы -> " + target.getName() + "] §f" + text);
        target.sendMessage("§d[" + player.getName() + " -> Вы] §f" + text);
        lastMessaged.put(player.getUniqueId(), target.getUniqueId());
        lastMessaged.put(target.getUniqueId(), player.getUniqueId());
        return true;
    }

    private boolean reply(CommandSender sender, String[] args) {
        if (args.length == 0) { sender.sendMessage(PREFIX + "§cИспользование: /r <сообщение>"); return true; }
        if (!(sender instanceof Player player)) { sender.sendMessage(PREFIX + "§cТолько для игроков."); return true; }
        UUID id = lastMessaged.get(player.getUniqueId());
        Player target = id == null ? null : plugin.getServer().getPlayer(id).orElse(null);
        if (target == null) { player.sendMessage(PREFIX + "§cВам пока некому отвечать."); return true; }
        String text = join(args, 0);
        player.sendMessage("§d[Вы -> " + target.getName() + "] §f" + text);
        target.sendMessage("§d[" + player.getName() + " -> Вы] §f" + text);
        lastMessaged.put(player.getUniqueId(), target.getUniqueId());
        lastMessaged.put(target.getUniqueId(), player.getUniqueId());
        return true;
    }

    private boolean online(CommandSender sender, String[] args) {
        if (!noArgs(sender, args)) return true;
        var players = plugin.getServer().getOnlinePlayers().values();
        String names = players.isEmpty() ? "никого" : String.join("§7, §f",
                players.stream().map(Player::getName).sorted(String.CASE_INSENSITIVE_ORDER).toList());
        sender.sendMessage(PREFIX + "§fОнлайн: §a" + players.size() + "§7/§a" + plugin.getServer().getMaxPlayers() + " §8| §f" + names);
        return true;
    }

    private boolean ping(CommandSender sender, String[] args) {
        if (!noArgs(sender, args)) return true;
        if (!(sender instanceof Player player)) { sender.sendMessage(PREFIX + "§cТолько для игроков."); return true; }
        sender.sendMessage(PREFIX + "§fВаш пинг: §a" + player.getPing() + " мс");
        return true;
    }

    private boolean rules(CommandSender sender, String[] args) {
        if (!noArgs(sender, args)) return true;
        sender.sendMessage("§6§lПравила сервера NEXORA");
        try {
            for (String line : Files.readAllLines(rulesFile)) sender.sendMessage(line);
        } catch (IOException ex) {
            plugin.getLogger().error("Could not read rules.txt", ex);
            sender.sendMessage(PREFIX + "§cНе удалось загрузить правила.");
        }
        return true;
    }

    private boolean help(CommandSender sender, String[] args) {
        if (!noArgs(sender, args)) return true;
        sender.sendMessage("§6§lКоманды NEXORA");
        sender.sendMessage("§e/spawn §7— телепортация на спавн");
        sender.sendMessage("§e/balance §7— ваш баланс");
        sender.sendMessage("§e/msg <игрок> <текст> §7— личное сообщение");
        sender.sendMessage("§e/r <текст> §7— ответить на сообщение");
        sender.sendMessage("§e/online §7— игроки онлайн");
        sender.sendMessage("§e/ping §7— ваш пинг");
        sender.sendMessage("§e/rules §7— правила сервера");
        sender.sendMessage("§e/setspawn §7— установить спавн (админ)");
        sender.sendMessage("§e/delspawn §7— удалить спавн (админ)");
        return true;
    }

    private boolean noArgs(CommandSender sender, String[] args) {
        if (args.length == 0) return true;
        sender.sendMessage(PREFIX + "§cУ команды нет аргументов.");
        return false;
    }

    private Player findOnline(String name) {
        return plugin.getServer().getOnlinePlayers().values().stream()
                .filter(p -> p.getName().equalsIgnoreCase(name)).findFirst().orElse(null);
    }

    private String join(String[] args, int start) {
        return String.join(" ", Arrays.copyOfRange(args, start, args.length));
    }
}
