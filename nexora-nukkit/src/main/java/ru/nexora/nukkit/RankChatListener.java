package ru.nexora.nukkit;

import cn.nukkit.event.EventHandler;
import cn.nukkit.event.Listener;
import cn.nukkit.event.player.PlayerChatEvent;
import ru.nexora.players.model.RankDefinition;

/** Applies rank prefix and color to public chat. */
public final class RankChatListener implements Listener {
    private final RankService ranks;
    public RankChatListener(RankService ranks) { this.ranks = ranks; }
    @EventHandler
    public void onChat(PlayerChatEvent event) {
        RankDefinition rank = ranks.rank(event.getPlayer().getUniqueId());
        event.setFormat(rank.color() + rank.prefix() + " §f" + event.getPlayer().getName() + " §7» §f%2$s");
    }
}
