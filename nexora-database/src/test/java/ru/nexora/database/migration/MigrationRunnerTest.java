package ru.nexora.database.migration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ru.nexora.database.SqliteDatabaseService;
import java.nio.file.Path;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;
class MigrationRunnerTest {
    @TempDir Path tempDir;
    @Test void appliesMigrationsOnlyOnce() throws Exception {
        try (SqliteDatabaseService db = new SqliteDatabaseService(tempDir.resolve("test.db"))) {
            MigrationRunner runner = new MigrationRunner(db); AtomicInteger calls = new AtomicInteger();
            DatabaseMigration one = migration(1, calls), two = migration(2, calls);
            assertEquals(2, runner.migrate(List.of(two, one)).get(5, TimeUnit.SECONDS));
            assertEquals(2, runner.migrate(List.of(one, two)).get(5, TimeUnit.SECONDS));
            assertEquals(2, calls.get());
            db.execute(c -> {
                try (Statement s = c.createStatement(); ResultSet rs = s.executeQuery("SELECT COUNT(*) FROM nexora_schema_history")) {
                    assertTrue(rs.next()); assertEquals(2, rs.getInt(1));
                }
            }).get(5, TimeUnit.SECONDS);
        }
    }
    private DatabaseMigration migration(int version, AtomicInteger calls) {
        return new DatabaseMigration() {
            public int version() { return version; }
            public String description() { return "test-" + version; }
            public void apply(java.sql.Connection c) { calls.incrementAndGet(); }
        };
    }
}
