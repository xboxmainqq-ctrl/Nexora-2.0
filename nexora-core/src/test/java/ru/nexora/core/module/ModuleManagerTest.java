package ru.nexora.core.module;

import org.junit.jupiter.api.Test;
import ru.nexora.api.module.ModuleContext;
import ru.nexora.api.module.NexoraModule;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class ModuleManagerTest {
    @Test
    void enablesInOrderAndDisablesInReverseOrder() {
        List<String> events = new ArrayList<>();
        ModuleManager manager = new ModuleManager(
                new ModuleContext(Path.of("build/test-data"), Logger.getLogger("test")));
        manager.register(module("alpha", events));
        manager.register(module("beta", events));

        manager.enableAll();
        manager.disableAll();

        assertEquals(List.of("enable-alpha", "enable-beta", "disable-beta", "disable-alpha"), events);
        assertTrue(manager.enabledNames().isEmpty());
    }

    @Test
    void rejectsDuplicateModuleNames() {
        ModuleManager manager = new ModuleManager(
                new ModuleContext(Path.of("build/test-data"), Logger.getLogger("test")));
        manager.register(module("alpha", new ArrayList<>()));
        assertThrows(IllegalArgumentException.class,
                () -> manager.register(module("alpha", new ArrayList<>())));
    }

    private NexoraModule module(String name, List<String> events) {
        return new NexoraModule() {
            @Override public String name() { return name; }
            @Override public void onEnable(ModuleContext context) { events.add("enable-" + name); }
            @Override public void onDisable() { events.add("disable-" + name); }
        };
    }
}
