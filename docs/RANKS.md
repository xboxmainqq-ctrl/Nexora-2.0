# NEXORA ranks

Rank storage is independent from player profiles and uses SQLite table `nx_player_ranks`.
Assignments are permanent when `expires_at` is null. Expired assignments are removed on lookup.

## Donor ranks

| Rank | Homes | Permission perks |
|---|---:|---|
| VIP | 2 | Hat permission |
| PREMIUM | 3 | Hat, self-feed (60 s cooldown) |
| HERO | 4 | Hat, self-feed, workbench permission |
| ELITE | 5 | Ender chest, workbench permission |
| OVERLORD | 7 | Ender chest, anvil permission |
| LEGEND | 8 | Ender chest, anvil, kit permission |
| PHANTOM | 10 | Repair, ender chest |
| TITAN | 12 | Repair, anvil |
| DIVINE | 15 | Repair, workbench |
| NEXUS | 20 | Repair, anvil, kit |

## Staff ranks

HELPER, BUILDER, MODERATOR, SR.MODERATOR, ADMIN, SR.ADMIN, DEVELOPER, CURATOR and OWNER are separate from donor ranks. They are never included in donor progression. Staff permission nodes are attached to the online player after their assignment loads.

Some perk nodes (hat, workbench, ender chest, anvil, repair, kit) are integration points for their respective gameplay systems and do not create those gameplay commands by themselves. PREMIUM+ self-feed is currently implemented.

## Commands

- `/rank` — view your current rank.
- `/ranks` — list donor ranks only.
- `/staffranks` — list administrative ranks only.
- `/setrank <player> <rank> [days]` — assign a rank to an online player. Omit days for permanent.
- `/delrank <player>` — remove a rank from an online player.

Rank management requires `nexora.rank.manage`. Administrative ranks can only be assigned or removed by the console or a player with OWNER rank. Rank data survives restarts; permissions are reattached when a player joins.

## Chat and scoreboard

Public chat uses the rank prefix, rank color, and a simple ASCII colon separator for broad Bedrock font compatibility. The sidebar displays player name, rank, balance, kills and deaths using a bright gold/blue/white palette.
