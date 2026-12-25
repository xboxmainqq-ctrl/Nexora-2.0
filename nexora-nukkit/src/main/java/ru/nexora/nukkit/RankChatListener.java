package ru.nexora.nukkit;

import cn.nukkit.Player;
import cn.nukkit.command.CommandSender;
import cn.nukkit.event.EventHandler;
import cn.nukkit.event.EventPriority;
import cn.nukkit.event.Listener;
import cn.nukkit.event.player.PlayerChatEvent;
import ru.nexora.players.model.RankDefinition;

/** Formats rank chat without leaking unresolved String.format placeholders. */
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
        String badge = badgePackAvailable ? rank.prefix() : "";
        String rankLabel = rank.key().equals("default")
                ? "§7ИГРОК"
                : rank.color() + "§l" + rank.displayName();
        String formatted = badge + " " + rankLabel + " §8│ §f§l" + sender.getName()
                + "§r §8» §f" + event.getMessage();

        event.setCancelled(true);
        for (CommandSender recipient : event.getRecipients()) {
            if (recipient instanceof Player player && player.isOnline()) {
                player.sendMessage(formatted);
            }
        }
    }
}
