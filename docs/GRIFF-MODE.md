# NEXORA Hybrid Grief — Mode Concept

## Direction

NEXORA is a Hybrid Grief server mode. It combines the accessible custom gameplay and competitive loops common on large Java/Bedrock grief servers with the risk and freedom of classic survival griefing.

This is a direction document, not a claim that these gameplay systems are already implemented.

## Core gameplay loop

1. Enter the survival world and gather resources.
2. Build, hide, reinforce, and maintain a base.
3. Find valuable loot through exploration, events, and other players.
4. Trade, improve equipment, and prepare for conflict.
5. Fight, raid, defend, and compete with clans.
6. Take part in timed events and seasonal competitions.

## Core systems

### Survival and world rules
- Open survival world with clearly documented PvP and protection rules.
- Resource gathering and meaningful exploration.
- Base building with raid/protection rules designed to avoid arbitrary grief exploits.
- World resets/seasons governed by a published schedule.

### PvP and raiding
- Open-world PvP in designated rule sets/areas.
- Raiding and base defense as central activities.
- Combat logging and abuse prevention.
- Clear raid windows or other counterplay rules if testing shows unrestricted offline raiding is unhealthy.

### Clans
- Create and manage clans.
- Ranks, invitations, shared identity, and clan progression.
- Clan-versus-clan wars and leaderboards.
- Shared storage or territory features only after abuse and duplication risks are addressed.

### Economy
- Server currency earned through gameplay.
- Player trading, shops, and auction house.
- Money sinks to control inflation.
- Transaction logging and anti-dupe validation.

### Loot and custom content
- Custom weapons, tools, armor, consumables, and utility items.
- Item rarity and special attributes where they add meaningful choices.
- Cases and rewards with transparent odds and non-pay-to-win safeguards.
- Airdrops, supply events, and world activities.

### Events and competition
- Scheduled and random events.
- Contested high-value objectives.
- Seasonal rankings and rewards.
- Events must remain playable for both solo players and clans.

### Quality, fairness, and moderation
- Anti-cheat and exploit monitoring.
- Protection against duplication, economy abuse, and combat exploits.
- Moderation and audit logs for staff actions.
- Monetization should focus on cosmetics, convenience within fair limits, and status; avoid selling decisive combat power.

## Original NEXORA identity

The mode should not be a one-to-one copy of any existing server. Candidate differentiators to prototype:
- Dynamic supply routes and contested extraction points.
- Multi-stage airdrop events with public map signals.
- Base reconnaissance tools with counterplay and limited uses.
- Clan contracts and rotating world objectives.
- A season archive showing clan achievements and notable events.

These are proposals, not locked specifications. Each should be tested for performance, balance, and exploitability before implementation.

## Development order

Gameplay implementation starts only after the Foundation is stable and the Nukkit-MOT adapter is verified.

1. Server adapter, player lifecycle, and persistent player profiles.
2. World rules, spawn, safe zones, and survival configuration.
3. Core PvP and combat protections.
4. Clan system.
5. Economy and player trading.
6. Base/raid rules and anti-exploit safeguards.
7. Custom items and loot.
8. Events, airdrops, and competitive rankings.
9. Season/wipe tooling, moderation, telemetry, and release hardening.

## Explicit non-goals for the selected direction

- Do not build a traditional class-based RPG as the primary mode.
- Do not add character levels, skill trees, or RPG stats unless a later gameplay decision explicitly requires them.
- Do not modify or fork Nukkit-MOT core as part of this phase.
