package ru.nexora.nukkit;

import cn.nukkit.Player;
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

    public RankService(NexoraPlugin plugin, RankRepository repository) {
        this.plugin = plugin; this.repository = repository;
    }
    public RankDefinition rank(UUID uuid) {
        RankAssignment assignment = assignments.get(uuid);
        return assignment == null || assignment.expired(Instant.now())
                ? RankDefinition.get("default") : RankDefinition.get(assignment.rankKey());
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
                if (online != null && error == null) plugin.refreshPlayerHud(online);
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
                if (online != null && error == null) plugin.refreshPlayerHud(online);
            });
        });
    }
    public RankRepository repository() { return repository; }
}
