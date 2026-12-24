# NEXORA Foundation 0.1

## Modules

| Module | Responsibility |
|---|---|
| nexora-api | Module lifecycle and database contracts |
| nexora-config | Properties configuration |
| nexora-logger | Central logging facade |
| nexora-database | Asynchronous SQLite and schema migrations |
| nexora-core | Module dependency ordering and lifecycle rollback |

## Runtime boundaries

- Nukkit-MOT remains the host server; this project does not fork or patch its core.
- Foundation modules avoid direct Nukkit imports so they can be unit-tested independently.
- A Nukkit adapter will be added only after the exact server API artifact and version are verified.
- Database work runs on a dedicated daemon executor. Never access players, levels, or world state from database worker threads.
- World/player mutations must be dispatched through the Nukkit server scheduler by the future host adapter.

## Database migrations

SQLite is the initial backend. WAL, foreign keys, and a busy timeout are enabled on connection initialization. All schema changes must use DatabaseMigration with a unique positive version. MigrationRunner creates nexora_schema_history, applies pending migrations in one transaction, and records applied versions. Gameplay modules must not create tables ad hoc.

## Module lifecycle

Modules declare required modules through dependencies(). The manager validates missing dependencies and cycles before startup, enables dependencies first, and disables modules in reverse order. A startup failure rolls back modules enabled during that startup attempt.

## Next tasks

1. Configuration validation and safe defaults.
2. Database shutdown/await semantics and connection tuning.
3. Nukkit-MOT adapter after confirming the exact API artifact and repository.
4. Integration tests against the target server build.
5. Packaging and release tasks.

## Compatibility

Target: Minecraft Bedrock 1.26.60, Nukkit-MOT, Java 21. Compatibility is not claimed until the adapter and integration tests run against the actual target server build.
