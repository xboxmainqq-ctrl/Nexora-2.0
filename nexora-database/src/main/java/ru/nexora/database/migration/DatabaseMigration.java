package ru.nexora.database.migration;
import java.sql.Connection;
public interface DatabaseMigration {
    int version();
    String description();
    void apply(Connection connection) throws Exception;
}
