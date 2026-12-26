package ru.nexora.nukkit;

import cn.nukkit.Player;
import cn.nukkit.entity.Entity;
import cn.nukkit.entity.projectile.EntityProjectile;
import cn.nukkit.event.EventHandler;
import cn.nukkit.event.Listener;
import cn.nukkit.event.entity.EntityDamageByEntityEvent;
import cn.nukkit.event.player.PlayerDeathEvent;
import ru.nexora.players.storage.PlayerRepository;

import java.util.UUID;

/** Persists PvP deaths and kill credit without blocking the server thread. */
public final class PlayerCombatListener implements Listener {
    private final NexoraPlugin plugin;
    private final PlayerRepository repository;
    private final PlayerHudService hud;

    public PlayerCombatListener(NexoraPlugin plugin, PlayerRepository repository, PlayerHudService hud) {
        this.plugin = plugin;
        this.repository = repository;
        this.hud = hud;
    }

    @EventHandler
    public void onPlayerDeath(PlayerDeathEvent event) {
        Player victim = event.getEntity();
        if(victim.getLevel()!=null && java.util.Set.of("nexora_dungeon","nexora_event_arena").contains(victim.getLevel().getFolderName()))return;
        UUID victimId = victim.getUniqueId();
        UUID killerId = findPlayerKiller(victim);

        repository.recordDeath(victimId, killerId).whenComplete((profiles, error) -> {
            if (!plugin.acceptsAsyncCallbacks()) return;
            try {
                plugin.getServer().getScheduler().scheduleTask(plugin, () -> {
                    if (!plugin.acceptsAsyncCallbacks()) return;
                    if (error != null) {
                        plugin.getLogger().error("Failed to save combat stats for " + victimId, error);
                        return;
                    }
                    for (var profile : profiles) {
                        Player online = plugin.getServer().getPlayer(profile.uuid()).orElse(null);
                        if (online != null) plugin.refreshPlayerHud(online);
                    }
                });
            } catch (RuntimeException schedulingError) {
                if (plugin.acceptsAsyncCallbacks()) {
                    plugin.getLogger().error("Could not schedule combat stats update for " + victimId, schedulingError);
                }
            }
        });
    }

    private UUID findPlayerKiller(Player victim) {
        if (!(victim.getLastDamageCause() instanceof EntityDamageByEntityEvent damage)) return null;
        Entity damager = damage.getDamager();
        if (damager instanceof Player player) return player.getUniqueId();
        if (damager instanceof EntityProjectile projectile && projectile.shootingEntity instanceof Player shooter) {
            return shooter.getUniqueId();
        }
        return null;
    }
}
