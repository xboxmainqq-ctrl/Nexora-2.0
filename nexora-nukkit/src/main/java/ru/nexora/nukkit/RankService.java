package ru.nexora.nukkit;

import cn.nukkit.Player;
import cn.nukkit.permission.PermissionAttachment;
import ru.nexora.players.model.RankAssignment;
import ru.nexora.players.model.RankDefinition;
import ru.nexora.players.storage.RankRepository;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Main-thread cache backed by asynchronous rank persistence. */
public final class RankService {
    private final NexoraPlugin plugin;
    private final RankRepository repository;
    private final Map<UUID, RankAssignment> assignments = new ConcurrentHashMap<>();
    private final Map<UUID, PermissionAttachment> attachments = new ConcurrentHashMap<>();

    public RankService(NexoraPlugin plugin, RankRepository repository) {
        this.plugin = plugin; this.repository = repository;
    }
    public RankDefinition rank(UUID uuid) {
        RankAssignment assignment = assignments.get(uuid);
        if (assignment == null) return RankDefinition.get("default");
        if (assignment.expired(Instant.now())) {
            assignments.remove(uuid, assignment);
            repository.remove(uuid);
            Player online = plugin.getServer().getPlayer(uuid).orElse(null);
            if (online != null && attachments.containsKey(uuid)) applyPermissions(online);
            return RankDefinition.get("default");
        }
        return RankDefinition.get(assignment.rankKey());
    }
    public void load(Player player) {
        UUID id = player.getUniqueId();
        repository.find(id).whenComplete((value, error) -> {
            if (!plugin.acceptsAsyncCallbacks()) return;
            plugin.getServer().getScheduler().scheduleTask(plugin, () -> {
                if (!plugin.acceptsAsyncCallbacks() || !player.isOnline()) return;
                if (error != null) {
                    plugin.getLogger().error("Could not load rank for " + player.getName(), error);
                    return;
                }
                if (value.isPresent()) assignments.put(id, value.get());
                else assignments.remove(id);
                applyPermissions(player);
                plugin.refreshPlayerHud(player);
            });
        });
    }
    public void assign(UUID id, String rank, Instant expiry, String issuer,
                       java.util.function.Consumer<Throwable> completion) {
        repository.assign(id, rank, expiry, issuer).whenComplete((ignored, error) -> {
            if (!plugin.acceptsAsyncCallbacks()) return;
            plugin.getServer().getScheduler().scheduleTask(plugin, () -> {
                if (error == null) assignments.put(id, new RankAssignment(id, rank, expiry, issuer));
                completion.accept(error);
                Player online = plugin.getServer().getPlayer(id).orElse(null);
                if (online != null && error == null) { applyPermissions(online); plugin.refreshPlayerHud(online); }
            });
        });
    }
    public void remove(UUID id, java.util.function.Consumer<Throwable> completion) {
        repository.remove(id).whenComplete((ignored, error) -> {
            if (!plugin.acceptsAsyncCallbacks()) return;
            plugin.getServer().getScheduler().scheduleTask(plugin, () -> {
                if (error == null) assignments.remove(id);
                completion.accept(error);
                Player online = plugin.getServer().getPlayer(id).orElse(null);
                if (online != null && error == null) { applyPermissions(online); plugin.refreshPlayerHud(online); }
            });
        });
    }
    private void applyPermissions(Player player) {
        UUID id = player.getUniqueId();
        PermissionAttachment old = attachments.remove(id);
        if (old != null) player.removeAttachment(old);
        PermissionAttachment attachment = player.addAttachment(plugin);
        for (String node : rank(id).permissions()) {
            if (node.equals("nexora.staff.*")) {
                for (String permission : new String[]{"nexora.staff.chat","nexora.staff.mute","nexora.staff.kick","nexora.staff.reports","nexora.staff.ban.temp","nexora.staff.build","nexora.staff.manage"}) attachment.setPermission(permission, true);
            } else if (node.equals("nexora.dev.*")) {
                attachment.setPermission("nexora.dev.debug", true);
                attachment.setPermission("nexora.dev.reload", true);
            } else if (node.equals("nexora.*")) {
                for (String permission : new String[]{
                        "nexora.rank.manage", "nexora.system.manage",
                        "nexora.command.setspawn", "nexora.command.delspawn",
                        "nexora.command.heal", "nexora.command.feed", "nexora.command.broadcast",
                        "nexora.perk.hat", "nexora.perk.feed", "nexora.perk.workbench",
                        "nexora.perk.enderchest", "nexora.perk.anvil", "nexora.perk.kit",
                        "nexora.perk.repair", "nexora.staff.chat", "nexora.staff.mute",
                        "nexora.staff.kick", "nexora.staff.reports", "nexora.staff.ban.temp",
                        "nexora.staff.build", "nexora.staff.manage", "nexora.dev.debug",
                        "nexora.dev.reload"}) attachment.setPermission(permission, true);
            } else attachment.setPermission(node, true);
        }
        attachments.put(id, attachment);
    }

    public void unload(Player player) {
        UUID id = player.getUniqueId();
        PermissionAttachment attachment = attachments.remove(id);
        if (attachment != null) player.removeAttachment(attachment);
        assignments.remove(id);
    }

    public RankRepository repository() { return repository; }
}
