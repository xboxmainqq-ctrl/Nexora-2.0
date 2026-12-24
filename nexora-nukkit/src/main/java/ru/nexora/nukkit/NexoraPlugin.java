package ru.nexora.nukkit;

import cn.nukkit.plugin.PluginBase;
import ru.nexora.api.module.ModuleContext;
import ru.nexora.core.module.ModuleManager;
import ru.nexora.database.SqliteDatabaseService;
import ru.nexora.players.PlayerModule;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.logging.Logger;

/**
 * Nukkit-MOT entry point. The adapter owns server lifecycle integration;
 * gameplay systems remain in independent NEXORA modules.
 */
public final class NexoraPlugin extends PluginBase {
    private ModuleManager moduleManager;
    private SqliteDatabaseService database;

    @Override
    public void onEnable() {
        try {
            Path dataDirectory = getDataFolder().toPath();
            Files.createDirectories(dataDirectory);

            database = new SqliteDatabaseService(dataDirectory.resolve("nexora.db"));
            ModuleContext context = new ModuleContext(dataDirectory, Logger.getLogger("NEXORA"), database);
            moduleManager = new ModuleManager(context);
            moduleManager.register(new BootstrapModule());
            moduleManager.register(new PlayerModule());
            moduleManager.enableAll();

            getLogger().info("NEXORA Foundation 0.2 enabled on Nukkit-MOT.");
        } catch (Exception exception) {
            getLogger().error("NEXORA failed to initialize; disabling plugin: " + exception);
            if (moduleManager != null) {
                moduleManager.disableAll();
            }
            if (database != null) {
                database.close();
            }
            getServer().getPluginManager().disablePlugin(this);
        }
    }

    @Override
    public void onDisable() {
        if (moduleManager != null) {
            moduleManager.disableAll();
        }
        if (database != null) {
            database.close();
            database = null;
        }
        getLogger().info("NEXORA stopped.");
    }

    private static final class BootstrapModule implements ru.nexora.api.module.NexoraModule {
        @Override
        public String name() {
            return "foundation-bootstrap";
        }

        @Override
        public void onEnable(ModuleContext context) {
            context.logger().info("NEXORA module lifecycle is ready.");
        }

        @Override
        public void onDisable() {
            // Feature modules will release their own resources here.
        }
    }
}
