package ru.nexora.nukkit;

import cn.nukkit.Player;
import cn.nukkit.event.EventHandler;
import cn.nukkit.event.EventPriority;
import cn.nukkit.event.Listener;
import cn.nukkit.event.player.PlayerChatEvent;
import ru.nexora.players.model.RankDefinition;

/**
 * Formats chat directly instead of relying on the server's format-string
 * substitution. Some Nukkit-MOT builds have forwarded %1$s/%2$s literally.
 */
public final class RankChatListener implements Listener {
    private final RankService ranks;
    private final boolean badgePackAvailable;

    public RankChatListener(RankService ranks, boolean badgePackAvailable) {
        this.ranks = ranks;
        this.badgePackAvailable = badgePackAvailable;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onChat(PlayerChatEvent event) {
        Player sender = event.getPlayer();
        RankDefinition rank = ranks.rank(sender.getUniqueId());

        // Until the client-side pack is confirmed, the plain-text fallback
        // prevents private-use code points from appearing as missing glyphs.
        String badge = badgePackAvailable ? rank.prefix() : rank.chatFallback();
        String formatted = badge + " §r§f" + sender.getName()
                + " §8» §f" + event.getMessage();

        // Cancel the vanilla formatter and send the already-rendered message.
        // This avoids literal %1$s/%2$s and guarantees a single chat line.
        event.setCancelled(true);
        for (Player recipient : event.getRecipients()) {
            if (recipient != null && recipient.isOnline()) {
                recipient.sendMessage(formatted);
            }
        }
    }
}
