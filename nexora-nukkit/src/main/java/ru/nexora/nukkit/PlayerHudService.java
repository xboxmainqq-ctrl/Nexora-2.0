package ru.nexora.nukkit;

import cn.nukkit.Player;
import cn.nukkit.network.protocol.types.DisplaySlot;
import cn.nukkit.network.protocol.types.SortOrder;
import cn.nukkit.scoreboard.scoreboard.IScoreboard;
import cn.nukkit.scoreboard.scoreboard.Scoreboard;
import cn.nukkit.scoreboard.scorer.PlayerScorer;
import ru.nexora.players.model.PlayerProfile;
import ru.nexora.players.model.RankDefinition;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Main-thread-only presentation layer for the player's sidebar and TAB score.
 * Database work is deliberately kept outside this class.
 */
public final class PlayerHudService {
    private final Map<UUID, IScoreboard> sidebars = new HashMap<>();
    private final Map<UUID, PlayerScorer> tabScorers = new HashMap<>();
    private final IScoreboard tabScoreboard = new Scoreboard(
            "nexora_tab",
            "§6NEXORA",
            "dummy",
            SortOrder.DESCENDING
    );

    public void show(Player player, PlayerProfile profile) {
        show(player, profile, RankDefinition.get("default"));
    }

    public void show(Player player, PlayerProfile profile, RankDefinition rank) {
        hide(player);

        IScoreboard sidebar = new Scoreboard(
                "nexora_profile",
                "§6§lNEXORA",
                "dummy",
                SortOrder.DESCENDING
        );
        sidebar.setLines(sidebarLines(profile, rank));
        sidebar.addViewer(player, DisplaySlot.SIDEBAR);
        sidebars.put(player.getUniqueId(), sidebar);

        PlayerScorer scorer = new PlayerScorer(player);
        tabScoreboard.addLine(scorer, toScore(profile.balance()));
        tabScoreboard.addViewer(player, DisplaySlot.LIST);
        tabScorers.put(player.getUniqueId(), scorer);
    }

    public void update(Player player, PlayerProfile profile) {
        update(player, profile, RankDefinition.get("default"));
    }

    public void update(Player player, PlayerProfile profile, RankDefinition rank) {
        IScoreboard sidebar = sidebars.get(player.getUniqueId());
        if (sidebar == null) {
            show(player, profile, rank);
        } else {
            sidebar.setLines(sidebarLines(profile, rank));
            PlayerScorer scorer = tabScorers.get(player.getUniqueId());
            if (scorer != null && tabScoreboard.getLine(scorer) != null) {
                tabScoreboard.getLine(scorer).setScore(toScore(profile.balance()));
            }
        }
    }

    public void hide(Player player) {
        UUID uuid = player.getUniqueId();
        IScoreboard sidebar = sidebars.remove(uuid);
        if (sidebar != null) {
            sidebar.removeViewer(player, DisplaySlot.SIDEBAR);
        }

        PlayerScorer scorer = tabScorers.remove(uuid);
        if (scorer != null) {
            tabScoreboard.removeLine(scorer);
            tabScoreboard.removeViewer(player, DisplaySlot.LIST);
        }
    }

    private List<String> sidebarLines(PlayerProfile profile, RankDefinition rank) {
        return List.of(
                "§b✦ §6NEXORA §b✦",
                "§fИгрок: §b" + profile.lastKnownName(),
                "§fРанг: " + rank.color() + rank.displayName(),
                "§fБаланс: §e" + profile.balance(),
                "§fУбийства: §a" + profile.kills(),
                "§fСмерти: §c" + profile.deaths(),
                "§b────────────",
                "§eNEXORA §f• §bGRIFF"
        );
    }

    private int toScore(long value) {
        return (int) Math.min(Integer.MAX_VALUE, value);
    }
}
