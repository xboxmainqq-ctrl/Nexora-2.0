package ru.nexora.api.module;
import java.util.List;
public interface NexoraModule {
    String name();
    default List<String> dependencies() { return List.of(); }
    default void onEnable(ModuleContext context) throws Exception {}
    default void onDisable() throws Exception {}
}
