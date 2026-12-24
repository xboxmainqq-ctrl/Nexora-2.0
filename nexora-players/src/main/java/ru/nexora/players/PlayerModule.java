package ru.nexora.players;

import ru.nexora.api.module.ModuleContext;
import ru.nexora.api.module.NexoraModule;
import ru.nexora.api.database.DatabaseService;
import ru.nexora.database.migration.MigrationRunner;
import ru.nexora.players.storage.PlayerRepository;
import ru.nexora.players.storage.PlayerSchemaMigration;

import java.util.List;
import java.util.concurrent.TimeUnit;

/** Initializes player persistence before gameplay modules are enabled. */
public final class PlayerModule implements NexoraModule {
    private PlayerRepository repository;

    @Override
    public String name() {
        return "players";
    }

    @Override
    public List<String> dependencies() {
        return List.of();
    }

    @Override
    public void onEnable(ModuleContext context) throws Exception {
        DatabaseService database = context.databaseService()
                .orElseThrow(() -> new IllegalStateException("Players module requires a database service"));
        new MigrationRunner(database)
                .migrate(List.of(new PlayerSchemaMigration()))
                .get(20, TimeUnit.SECONDS);
        repository = new PlayerRepository(database);
        context.logger().info("Player profiles and economy storage are ready.");
    }

    public PlayerRepository repository() {
        if (repository == null) throw new IllegalStateException("Players module is not enabled");
        return repository;
    }

    @Override
    public void onDisable() {
        repository = null;
    }
}
