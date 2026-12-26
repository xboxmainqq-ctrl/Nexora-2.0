package ru.nexora.nukkit;

import cn.nukkit.Player;
import cn.nukkit.event.EventHandler;
import cn.nukkit.event.Listener;
import cn.nukkit.event.EventPriority;
import cn.nukkit.event.player.PlayerJoinEvent;
import cn.nukkit.event.player.PlayerQuitEvent;
import cn.nukkit.event.player.PlayerTeleportEvent;
import ru.nexora.players.storage.PlayerRepository;

import java.util.UUID;

/** Loads player persistence without blocking Nukkit's main thread. */
public final class PlayerJoinListener implements Listener {
    private final NexoraPlugin plugin;
    private final PlayerRepository repository;
    private final PlayerHudService hud;
    private final RankService ranks;

    public PlayerJoinListener(NexoraPlugin plugin, PlayerRepository repository, PlayerHudService hud, RankService ranks) {
        this.plugin = plugin;
        this.repository = repository;
        this.hud = hud;
        this.ranks = ranks;
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        UUID uuid = player.getUniqueId();
        String name = player.getName();

        repository.loadOrCreate(uuid, name).whenComplete((profile, error) -> {
            if (!plugin.acceptsAsyncCallbacks()) return;

            try {
                plugin.getServer().getScheduler().scheduleTask(plugin, () -> {
                    if (!plugin.acceptsAsyncCallbacks()) return;
                    Player online = plugin.getServer().getPlayer(uuid).orElse(null);
                    if (online == null) return;

                    if (error != null) {
                        plugin.getLogger().error("Failed to load profile for " + name, error);
                        online.sendMessage("§cНе удалось загрузить профиль. Попробуйте перезайти позже.");
                        return;
                    }

                    hud.show(online, profile, ranks.rank(uuid));
                    ranks.load(online);
                    online.sendMessage(VisualTheme.icon(plugin.uiGlyphs(online),0)+VisualTheme.BRAND+" §8» §fДобро пожаловать, §d"+online.getName()+"!");
                    online.sendMessage("§7Начать игру: §d/menu §8• §7Задания: §d/quests §8• §7Помощь: §d/guide");
                    online.sendMessage(VisualTheme.icon(plugin.uiGlyphs(online),1)+"§7Баланс: §6" + profile.balance() + " монет §8│ §7/hud §8• §7/uistyle");
                });
            } catch (RuntimeException schedulingError) {
                if (plugin.acceptsAsyncCallbacks()) {
                    plugin.getLogger().error("Could not schedule profile completion for " + name, schedulingError);
                }
            }
        });
    }

    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true)
    public void updateZone(PlayerTeleportEvent event){
        if(event.getFrom()==null||event.getTo()==null||event.getFrom().getLevel()==event.getTo().getLevel())return;
        Player player=event.getPlayer();
        plugin.getServer().getScheduler().scheduleDelayedTask(plugin,()->{
            if(player.isOnline())plugin.refreshPlayerHud(player);
        },2);
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        hud.hide(event.getPlayer());
        ranks.unload(event.getPlayer());
    }
}
