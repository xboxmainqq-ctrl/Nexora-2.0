package ru.nexora.nukkit;

import cn.nukkit.Player;
import cn.nukkit.network.protocol.types.DisplaySlot;
import cn.nukkit.network.protocol.types.SortOrder;
import cn.nukkit.scoreboard.scoreboard.IScoreboard;
import cn.nukkit.scoreboard.scoreboard.Scoreboard;
import ru.nexora.players.model.PlayerProfile;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Main-thread-only presentation layer for the player's NEXORA sidebar.
 * Database work is deliberately kept outside this class.
 */
public final class PlayerHudService {
    private final Map<UUID, IScoreboard> scoreboards = new HashMap<>();

    public void show(Player player, PlayerProfile profile) {
        IScoreboard scoreboard = new Scoreboard(
                "nexora_profile",
                "§6§lNEXORA",
                "dummy",
                SortOrder.DESCENDING
        );
        scoreboard.setLines(lines(profile));
        scoreboard.addViewer(player, DisplaySlot.SIDEBAR);
        scoreboards.put(player.getUniqueId(), scoreboard);
    }

    public void update(Player player, PlayerProfile profile) {
        IScoreboard scoreboard = scoreboards.get(player.getUniqueId());
        if (scoreboard == null) {
            show(player, profile);
            return;
        }
        scoreboard.setLines(lines(profile));
    }

    public void hide(Player player) {
        IScoreboard scoreboard = scoreboards.remove(player.getUniqueId());
        if (scoreboard != null) {
            scoreboard.removeViewer(player, DisplaySlot.SIDEBAR);
        }
    }

    private List<String> lines(PlayerProfile profile) {
        return List.of(
                "§8§m----------------",
                "§7Игрок: §f" + profile.lastKnownName(),
                "§7Баланс: §e" + profile.balance(),
                "§7Убийства: §a" + profile.kills(),
                "§7Смерти: §c" + profile.deaths(),
                "§8§m----------------",
                "§6NEXORA §7• §fGRIFF"
        );
    }
}
