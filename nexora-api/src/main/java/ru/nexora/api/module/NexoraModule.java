package ru.nexora.api.module;

/**
 * Lifecycle contract implemented by every NEXORA module.
 */
public interface NexoraModule {
    String name();

    default void onEnable(ModuleContext context) throws Exception {
    }

    default void onDisable() throws Exception {
    }
}
