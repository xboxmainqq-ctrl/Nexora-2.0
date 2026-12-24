# NEXORA

Hybrid Grief platform for Minecraft Bedrock 1.26.60 on Nukkit-MOT and Java 21.

NEXORA combines the competitive survival and custom gameplay ideas found on large Java/Bedrock grief servers with classic raiding, open PvP, base building, and original server systems.

## Project principles

- Keep Nukkit-MOT as the server runtime; do not fork or rewrite the core in this phase.
- Build NEXORA as independently testable modules with a shared API.
- Keep world/player mutations on the server thread.
- Run database operations asynchronously and persist data safely.
- Start with SQLite; keep the storage layer extensible for MySQL/MariaDB.
- Validate compatibility with integration tests instead of assuming it.
- Prioritize fair, readable gameplay loops over pay-to-win mechanics.

## Game mode direction

The selected direction is **Hybrid Grief**:
- Survival, resource gathering, base building, raiding, and open PvP.
- Clans, wars, economy, shops, auctions, and progression through gameplay.
- Custom items, cases, events, airdrops, and competitive activities.
- Original NEXORA mechanics rather than a direct copy of another server.

See [docs/GRIFF-MODE.md](docs/GRIFF-MODE.md) for the initial mode concept.

## Development

The initial implementation is being developed on the `foundation/0.1` branch. See the project documentation there for architecture, scope, and setup.

## Target environment

- Minecraft Bedrock: 1.26.60
- Server software: Nukkit-MOT
- Java: 21
- Build: Gradle
