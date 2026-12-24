package ru.nexora.core.module;

import ru.nexora.api.module.ModuleContext;
import ru.nexora.api.module.NexoraModule;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.logging.Level;

/**
 * Deterministic module lifecycle manager. Modules are enabled in registration
 * order and disabled in reverse order.
 */
public final class ModuleManager {
    private final Map<String, NexoraModule> registered = new LinkedHashMap<>();
    private final Map<String, NexoraModule> enabled = new LinkedHashMap<>();
    private final ModuleContext context;

    public ModuleManager(ModuleContext context) {
        this.context = Objects.requireNonNull(context, "context");
    }

    public synchronized void register(NexoraModule module) {
        Objects.requireNonNull(module, "module");
        String name = Objects.requireNonNull(module.name(), "module.name");
        if (name.isBlank()) throw new IllegalArgumentException("Module name cannot be blank");
        if (registered.putIfAbsent(name, module) != null) {
            throw new IllegalArgumentException("Duplicate module: " + name);
        }
    }

    public synchronized void enableAll() {
        for (NexoraModule module : registered.values()) {
            try {
                module.onEnable(context);
                enabled.put(module.name(), module);
                context.logger().info("Enabled module: " + module.name());
            } catch (Exception exception) {
                context.logger().log(Level.SEVERE, "Failed to enable module: " + module.name(), exception);
                disableAll();
                throw new IllegalStateException("Module startup failed: " + module.name(), exception);
            }
        }
    }

    public synchronized void disableAll() {
        NexoraModule[] modules = enabled.values().toArray(NexoraModule[]::new);
        for (int i = modules.length - 1; i >= 0; i--) {
            NexoraModule module = modules[i];
            try {
                module.onDisable();
            } catch (Exception exception) {
                context.logger().log(Level.SEVERE, "Failed to disable module: " + module.name(), exception);
            }
            enabled.remove(module.name());
        }
    }

    public synchronized Collection<String> registeredNames() {
        return java.util.List.copyOf(registered.keySet());
    }

    public synchronized Collection<String> enabledNames() {
        return java.util.List.copyOf(enabled.keySet());
    }
}
