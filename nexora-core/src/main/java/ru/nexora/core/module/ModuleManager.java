package ru.nexora.core.module;
import ru.nexora.api.module.ModuleContext;
import ru.nexora.api.module.NexoraModule;
import java.util.*;
import java.util.logging.Level;
public final class ModuleManager {
    private final Map<String, NexoraModule> registered = new LinkedHashMap<>();
    private final Map<String, NexoraModule> enabled = new LinkedHashMap<>();
    private final ModuleContext context;
    public ModuleManager(ModuleContext context) { this.context = Objects.requireNonNull(context); }
    public synchronized void register(NexoraModule module) {
        Objects.requireNonNull(module);
        String name = Objects.requireNonNull(module.name(), "module.name");
        if (name.isBlank()) throw new IllegalArgumentException("Module name cannot be blank");
        if (registered.putIfAbsent(name, module) != null) throw new IllegalArgumentException("Duplicate module: " + name);
    }
    public synchronized void enableAll() {
        List<NexoraModule> ordered = resolveOrder();
        try {
            for (NexoraModule module : ordered) {
                if (enabled.containsKey(module.name())) continue;
                module.onEnable(context);
                enabled.put(module.name(), module);
                context.logger().info("Enabled module: " + module.name());
            }
        } catch (Exception exception) {
            context.logger().log(Level.SEVERE, "Module startup failed; rolling back", exception);
            disableAll();
            throw new IllegalStateException("Module startup failed", exception);
        }
    }
    private List<NexoraModule> resolveOrder() {
        List<NexoraModule> result = new ArrayList<>();
        Set<String> visited = new HashSet<>(), visiting = new HashSet<>();
        for (String name : registered.keySet()) visit(name, visited, visiting, result);
        return result;
    }
    private void visit(String name, Set<String> visited, Set<String> visiting, List<NexoraModule> result) {
        if (visited.contains(name)) return;
        if (!visiting.add(name)) throw new IllegalStateException("Module dependency cycle at: " + name);
        NexoraModule module = registered.get(name);
        if (module == null) throw new IllegalStateException("Required module is not registered: " + name);
        for (String dependency : module.dependencies()) {
            if (!registered.containsKey(dependency)) throw new IllegalStateException("Module " + name + " requires missing module: " + dependency);
            visit(dependency, visited, visiting, result);
        }
        visiting.remove(name);
        visited.add(name);
        result.add(module);
    }
    public synchronized void disableAll() {
        NexoraModule[] modules = enabled.values().toArray(NexoraModule[]::new);
        for (int i = modules.length - 1; i >= 0; i--) {
            NexoraModule module = modules[i];
            try { module.onDisable(); }
            catch (Exception exception) { context.logger().log(Level.SEVERE, "Failed to disable " + module.name(), exception); }
            enabled.remove(module.name());
        }
    }
    public synchronized Collection<String> registeredNames() { return List.copyOf(registered.keySet()); }
    public synchronized Collection<String> enabledNames() { return List.copyOf(enabled.keySet()); }
}
