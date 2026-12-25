package ru.nexora.nukkit;

import cn.nukkit.event.EventHandler;
import cn.nukkit.event.Listener;
import cn.nukkit.event.player.PlayerChatEvent;
import ru.nexora.players.model.RankDefinition;

/** Applies rank badges only when the server actually loaded the matching Bedrock pack. */
public final class RankChatListener implements Listener {
    private final RankService ranks;
    private final boolean badgePackAvailable;

    public RankChatListener(RankService ranks, boolean badgePackAvailable) {
        this.ranks = ranks;
        this.badgePackAvailable = badgePackAvailable;
    }

    @EventHandler
    public void onChat(PlayerChatEvent event) {
        RankDefinition rank = ranks.rank(event.getPlayer().getUniqueId());
        // Never leak private-use Unicode characters to clients without the matching pack.
        String prefix = badgePackAvailable ? rank.prefix() : rank.chatFallback();
        // PlayerChatEvent uses String.format: %1$s is the display name, %2$s is the message.
        event.setFormat(prefix + " §r§f%1$s§7: §f%2$s");
    }
}
