package ru.nexora.nukkit;

import cn.nukkit.event.EventHandler;
import cn.nukkit.event.Listener;
import cn.nukkit.event.player.PlayerChatEvent;
import ru.nexora.players.model.RankDefinition;

/** Applies a custom Bedrock font badge and a clean separator to public chat. */
public final class RankChatListener implements Listener {
    private final RankService ranks;

    public RankChatListener(RankService ranks) {
        this.ranks = ranks;
    }

    @EventHandler
    public void onChat(PlayerChatEvent event) {
        RankDefinition rank = ranks.rank(event.getPlayer().getUniqueId());
        // The badge is a full-colour PUA glyph supplied by the NEXORA resource pack.
        event.setFormat(rank.prefix() + " §f" + event.getPlayer().getName() + "§7: §f%2$s");
    }
}
