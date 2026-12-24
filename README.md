# NEXORA

Modular Hybrid Survival + RPG + PvP platform for Minecraft Bedrock 1.26.60 on Nukkit-MOT and Java 21.

## Project principles

- Keep Nukkit-MOT as the server runtime; do not fork or rewrite the core in this phase.
- Build NEXORA as independently testable modules with a shared API.
- Keep world/player mutations on the server thread.
- Run database operations asynchronously and persist data safely.
- Start with SQLite; keep the storage layer extensible for MySQL/MariaDB.
- Validate compatibility with integration tests instead of assuming it.

## Development

The initial implementation is being developed on the `foundation/0.1` branch. See the project documentation there for architecture, scope, and setup.

## Target environment

- Minecraft Bedrock: 1.26.60
- Server software: Nukkit-MOT
- Java: 21
- Build: Gradle
