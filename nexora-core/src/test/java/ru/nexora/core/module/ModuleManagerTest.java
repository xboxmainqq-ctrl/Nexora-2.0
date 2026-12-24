package ru.nexora.core.module;
import org.junit.jupiter.api.Test;
import ru.nexora.api.module.ModuleContext;
import ru.nexora.api.module.NexoraModule;
import java.nio.file.Path;
import java.util.*;
import java.util.logging.Logger;
import static org.junit.jupiter.api.Assertions.*;
class ModuleManagerTest {
    private ModuleManager manager() { return new ModuleManager(new ModuleContext(Path.of("build/test-data"), Logger.getLogger("test"))); }
    private NexoraModule module(String name, List<String> deps, List<String> events) {
        return new NexoraModule() {
            public String name() { return name; }
            public List<String> dependencies() { return deps; }
            public void onEnable(ModuleContext c) { events.add("enable-" + name); }
            public void onDisable() { events.add("disable-" + name); }
        };
    }
    @Test void enablesDependenciesFirstAndDisablesInReverse() {
        List<String> events = new ArrayList<>(); ModuleManager m = manager();
        m.register(module("gameplay", List.of("storage"), events)); m.register(module("storage", List.of(), events));
        m.enableAll(); m.disableAll();
        assertEquals(List.of("enable-storage", "enable-gameplay", "disable-gameplay", "disable-storage"), events);
    }
    @Test void rejectsDuplicateNames() {
        ModuleManager m = manager(); m.register(module("a", List.of(), new ArrayList<>()));
        assertThrows(IllegalArgumentException.class, () -> m.register(module("a", List.of(), new ArrayList<>())));
    }
    @Test void rejectsMissingDependencies() {
        ModuleManager m = manager(); m.register(module("a", List.of("missing"), new ArrayList<>()));
        assertThrows(IllegalStateException.class, m::enableAll);
    }
    @Test void rejectsCycles() {
        ModuleManager m = manager(); m.register(module("a", List.of("b"), new ArrayList<>()));
        m.register(module("b", List.of("a"), new ArrayList<>()));
        assertThrows(IllegalStateException.class, m::enableAll);
    }
    @Test void rollsBackWhenStartupFails() {
        List<String> events = new ArrayList<>(); ModuleManager m = manager();
        m.register(module("first", List.of(), events));
        m.register(new NexoraModule() {
            public String name() { return "broken"; }
            public void onEnable(ModuleContext c) { throw new IllegalStateException("boom"); }
        });
        assertThrows(IllegalStateException.class, m::enableAll);
        assertEquals(List.of("enable-first", "disable-first"), events);
        assertTrue(m.enabledNames().isEmpty());
    }
}
