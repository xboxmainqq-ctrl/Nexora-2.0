# NEXORA Foundation 0.1

## Scope

Foundation 0.1 establishes the platform layer before gameplay systems are added.

Included modules:

| Module | Responsibility |
|---|---|
| nexora-api | Stable module lifecycle and service contracts |
| nexora-config | Dependency-free properties configuration |
| nexora-logger | Central logging facade |
| nexora-database | Asynchronous SQLite access |
| nexora-core | Module registration and lifecycle orchestration |

## Runtime boundaries

- Nukkit-MOT remains the host server; this project does not fork or patch its core.
- The initial modules avoid direct Nukkit imports so the platform layer can be unit-tested independently.
- A dedicated Nukkit adapter will be added after the server API/version is pinned and verified.
- Database work runs on a dedicated daemon executor. Never access players, levels, or world state from database worker threads.
- Calls that mutate server state must be dispatched through the Nukkit server scheduler by the future host adapter.

## Storage

SQLite is the initial backend. WAL, foreign keys, and a bounded busy timeout are enabled on connection initialization. Schema changes must be introduced as ordered, versioned migrations in a follow-up task; gameplay modules must not create tables ad hoc.

## Next tasks

1. Add migration runner and migration history table.
2. Add configuration validation and safe defaults.
3. Add lifecycle rollback and dependency ordering for modules.
4. Add Nukkit-MOT adapter after confirming the exact API artifact and repository.
5. Add integration tests against the target server build.
6. Add CI build and test workflow.

## Compatibility

Target: Minecraft Bedrock 1.26.60, Nukkit-MOT, Java 21. Compatibility is not claimed until the adapter and integration tests run against the actual target server build.
