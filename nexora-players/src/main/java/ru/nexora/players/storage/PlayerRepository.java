package ru.nexora.players.storage;

import ru.nexora.api.database.DatabaseService;
import ru.nexora.players.model.PlayerProfile;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/**
 * Asynchronous SQLite-backed player repository. Every operation is executed
 * by DatabaseService away from the server thread.
 */
public final class PlayerRepository {
    private final DatabaseService database;

    public PlayerRepository(DatabaseService database) {
        this.database = Objects.requireNonNull(database, "database");
    }

    public CompletableFuture<PlayerProfile> loadOrCreate(UUID uuid, String currentName) {
        Objects.requireNonNull(uuid, "uuid");
        if (currentName == null || currentName.isBlank()) {
            throw new IllegalArgumentException("Player name cannot be blank");
        }
        CompletableFuture<PlayerProfile> result = new CompletableFuture<>();
        database.execute(connection -> {
            String now = Instant.now().toString();
            try (PreparedStatement insert = connection.prepareStatement("""
                    INSERT OR IGNORE INTO nx_players
                    (uuid, last_known_name, first_seen, last_seen) VALUES (?, ?, ?, ?)
                    """)) {
                insert.setString(1, uuid.toString());
                insert.setString(2, currentName);
                insert.setString(3, now);
                insert.setString(4, now);
                insert.executeUpdate();
            }
            try (PreparedStatement update = connection.prepareStatement(
                    "UPDATE nx_players SET last_known_name = ?, last_seen = ? WHERE uuid = ?")) {
                update.setString(1, currentName);
                update.setString(2, now);
                update.setString(3, uuid.toString());
                update.executeUpdate();
            }
            result.complete(readProfile(connection, uuid).orElseThrow());
        }).exceptionally(error -> {
            result.completeExceptionally(unwrap(error));
            return null;
        });
        return result;
    }

    public CompletableFuture<Optional<PlayerProfile>> find(UUID uuid) {
        Objects.requireNonNull(uuid, "uuid");
        CompletableFuture<Optional<PlayerProfile>> result = new CompletableFuture<>();
        database.execute(connection -> result.complete(readProfile(connection, uuid)))
                .exceptionally(error -> {
                    result.completeExceptionally(unwrap(error));
                    return null;
                });
        return result;
    }

    /** Global offline-inclusive leaderboard. Fixed sort fields; no client SQL. */
    public enum TopMetric { BALANCE, KILLS }
    public record TopEntry(UUID uuid, String name, long value) {}
    public CompletableFuture<java.util.List<TopEntry>> top(TopMetric metric, int limit) {
        Objects.requireNonNull(metric);
        if(limit<1||limit>50)return CompletableFuture.failedFuture(new IllegalArgumentException("Invalid limit"));
        String field=metric==TopMetric.BALANCE?"balance":"kills";
        CompletableFuture<java.util.List<TopEntry>> result=new CompletableFuture<>();
        database.execute(c->{
            var entries=new java.util.ArrayList<TopEntry>();
            // Staff deliberately excluded even where they may have created test balances.
            String sql="SELECT p.uuid,p.last_known_name,p."+field+" FROM nx_players p LEFT JOIN nx_player_ranks r ON r.player_uuid=p.uuid "+
                "WHERE p."+field+">0 AND (r.rank_key IS NULL OR LOWER(r.rank_key) NOT IN ('helper','builder','moderator','srmoderator','admin','sradmin','developer','curator','owner') OR (r.expires_at IS NOT NULL AND julianday(r.expires_at)<=julianday('now'))) "+
                "ORDER BY p."+field+" DESC,LOWER(p.last_known_name),p.uuid LIMIT ?";
            try(var q=c.prepareStatement(sql)){q.setInt(1,limit);try(var rows=q.executeQuery()){while(rows.next())entries.add(new TopEntry(UUID.fromString(rows.getString(1)),rows.getString(2),rows.getLong(3)));}}
            result.complete(java.util.List.copyOf(entries));
        }).exceptionally(e->{result.completeExceptionally(unwrap(e));return null;});
        return result;
    }

    /**
     * Applies a signed balance change and records it in the ledger atomically.
     * Positive delta deposits money; negative delta withdraws money.
     */
    public CompletableFuture<PlayerProfile> changeBalance(UUID uuid, long delta, String description) {
        Objects.requireNonNull(uuid, "uuid");
        if (delta == 0) throw new IllegalArgumentException("Balance change cannot be zero");
        if (description == null || description.isBlank()) {
            throw new IllegalArgumentException("Transaction description cannot be blank");
        }
        CompletableFuture<PlayerProfile> result = new CompletableFuture<>();
        database.execute(connection -> {
            boolean previousAutoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
            try {
                try (PreparedStatement update = connection.prepareStatement("""
                        UPDATE nx_players SET balance = balance + ?
                        WHERE uuid = ? AND balance + ? >= 0
                        """)) {
                    update.setLong(1, delta);
                    update.setString(2, uuid.toString());
                    update.setLong(3, delta);
                    if (update.executeUpdate() != 1) {
                        throw new IllegalStateException("Player not found or insufficient funds");
                    }
                }
                try (PreparedStatement ledger = connection.prepareStatement("""
                        INSERT INTO nx_economy_transactions
                        (player_uuid, amount, transaction_type, description)
                        VALUES (?, ?, ?, ?)
                        """)) {
                    ledger.setString(1, uuid.toString());
                    ledger.setLong(2, delta);
                    ledger.setString(3, delta > 0 ? "DEPOSIT" : "WITHDRAW");
                    ledger.setString(4, description);
                    ledger.executeUpdate();
                }
                PlayerProfile profile = readProfile(connection, uuid).orElseThrow();
                connection.commit();
                result.complete(profile);
            } catch (Exception exception) {
                connection.rollback();
                throw exception;
            } finally {
                connection.setAutoCommit(previousAutoCommit);
            }
        }).exceptionally(error -> {
            result.completeExceptionally(unwrap(error));
            return null;
        });
        return result;
    }


    /**
     * Records a death and, when applicable, credits a distinct player killer.
     * Both counters are changed in one database transaction.
     */
    public CompletableFuture<java.util.List<PlayerProfile>> recordDeath(UUID victimUuid, UUID killerUuid) {
        Objects.requireNonNull(victimUuid, "victimUuid");
        CompletableFuture<java.util.List<PlayerProfile>> result = new CompletableFuture<>();
        database.execute(connection -> {
            boolean previousAutoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
            try {
                try (PreparedStatement death = connection.prepareStatement(
                        "UPDATE nx_players SET deaths = deaths + 1 WHERE uuid = ?")) {
                    death.setString(1, victimUuid.toString());
                    if (death.executeUpdate() != 1) {
                        throw new IllegalStateException("Victim profile not found");
                    }
                }
                boolean creditedKiller = killerUuid != null && !killerUuid.equals(victimUuid);
                if (creditedKiller) {
                    try (PreparedStatement kill = connection.prepareStatement(
                            "UPDATE nx_players SET kills = kills + 1 WHERE uuid = ?")) {
                        kill.setString(1, killerUuid.toString());
                        creditedKiller = kill.executeUpdate() == 1;
                    }
                }
                java.util.List<PlayerProfile> updated = new java.util.ArrayList<>();
                updated.add(readProfile(connection, victimUuid).orElseThrow());
                if (creditedKiller) readProfile(connection, killerUuid).ifPresent(updated::add);
                connection.commit();
                result.complete(java.util.List.copyOf(updated));
            } catch (Exception exception) {
                connection.rollback();
                throw exception;
            } finally {
                connection.setAutoCommit(previousAutoCommit);
            }
        }).exceptionally(error -> {
            result.completeExceptionally(unwrap(error));
            return null;
        });
        return result;
    }

    /** Idempotent adjustment for a single gameplay transaction; both balance and ledger are atomic. */
    public CompletableFuture<Void> adjustGameplay(UUID uuid,long delta,String token) {
        Objects.requireNonNull(uuid);
        if(delta==0||delta>1000000000L||delta< -1000000000L||token==null||!token.matches("[A-Z_]{1,24}:[0-9a-f-]{36}"))
            return CompletableFuture.failedFuture(new IllegalArgumentException("Invalid adjustment"));
        return database.execute(connection -> {
            connection.setAutoCommit(false);
            try {
                boolean exists=false;
                try(PreparedStatement find=connection.prepareStatement("SELECT amount FROM nx_economy_transactions WHERE player_uuid=? AND description=?")){
                    find.setString(1,uuid.toString());find.setString(2,token);
                    try(ResultSet row=find.executeQuery()){if(row.next()){if(row.getLong(1)!=delta)throw new IllegalStateException("Transaction mismatch");exists=true;}}
                }
                if(!exists){
                    try(PreparedStatement update=connection.prepareStatement("UPDATE nx_players SET balance=balance+? WHERE uuid=? AND balance>=? AND balance<=?")){
                        update.setLong(1,delta);update.setString(2,uuid.toString());update.setLong(3,Math.max(0,-delta));update.setLong(4,Long.MAX_VALUE-Math.max(0,delta));
                        if(update.executeUpdate()!=1)throw new IllegalStateException("Insufficient funds or profile unavailable");
                    }
                    try(PreparedStatement log=connection.prepareStatement("INSERT INTO nx_economy_transactions(player_uuid,amount,transaction_type,description) VALUES (?,?,?,?)")){
                        log.setString(1,uuid.toString());log.setLong(2,delta);log.setString(3,delta>0?"DEPOSIT":"WITHDRAW");log.setString(4,token);log.executeUpdate();
                    }
                }
                connection.commit();
            }catch(Exception e){connection.rollback();throw e;}
            finally{connection.setAutoCommit(true);}
        });
    }

    /** Transfers between existing profiles in one transaction, including both ledger rows. */
    public CompletableFuture<Void> transfer(UUID from, UUID to, long amount) {
        Objects.requireNonNull(from); Objects.requireNonNull(to);
        if (from.equals(to) || amount <= 0 || amount > 1000000000L)
            return CompletableFuture.failedFuture(new IllegalArgumentException("Invalid transfer"));
        return database.execute(connection -> {
            connection.setAutoCommit(false);
            try {
                try (PreparedStatement debit=connection.prepareStatement("UPDATE nx_players SET balance=balance-? WHERE uuid=? AND balance>=?")) {
                    debit.setLong(1,amount); debit.setString(2,from.toString()); debit.setLong(3,amount);
                    if(debit.executeUpdate()!=1)throw new IllegalStateException("Insufficient funds");
                }
                try (PreparedStatement credit=connection.prepareStatement("UPDATE nx_players SET balance=balance+? WHERE uuid=? AND balance<=?")) {
                    credit.setLong(1,amount);credit.setString(2,to.toString());credit.setLong(3,Long.MAX_VALUE-amount);
                    if(credit.executeUpdate()!=1)throw new IllegalStateException("Target unavailable");
                }
                try (PreparedStatement log=connection.prepareStatement("INSERT INTO nx_economy_transactions(player_uuid,amount,transaction_type,description) VALUES (?,?,?,?)")) {
                    log.setString(1,from.toString());log.setLong(2,-amount);log.setString(3,"WITHDRAW");log.setString(4,"PAY_TO:"+to);log.executeUpdate();
                    log.setString(1,to.toString());log.setLong(2,amount);log.setString(3,"DEPOSIT");log.setString(4,"PAY_FROM:"+from);log.executeUpdate();
                }
                connection.commit();
            } catch(Exception e){connection.rollback();throw e;}
            finally {connection.setAutoCommit(true);}
        });
    }

    /** Atomic harvest credit with a durable daily limit; the shared ledger is the source of truth. */
    public CompletableFuture<Long> rewardHarvest(UUID uuid, long amount, long dailyCap) {
        Objects.requireNonNull(uuid, "uuid");
        if (amount <= 0 || amount > 10000 || dailyCap <= 0 || dailyCap > 1000000)
            throw new IllegalArgumentException("Invalid harvest reward");
        CompletableFuture<Long> result = new CompletableFuture<>();
        database.execute(connection -> {
            connection.setAutoCommit(false);
            long award;
            try {
                long earned;
                try (PreparedStatement query = connection.prepareStatement(
                        "SELECT COALESCE(SUM(amount),0) FROM nx_economy_transactions WHERE player_uuid=? AND description='FARM_HARVEST' AND created_at>=date('now')")) {
                    query.setString(1,uuid.toString());
                    try (ResultSet row = query.executeQuery()) { earned = row.next() ? row.getLong(1) : 0; }
                }
                award = Math.min(amount, Math.max(0, dailyCap - earned));
                if (award > 0) {
                    try (PreparedStatement update = connection.prepareStatement(
                            "UPDATE nx_players SET balance=balance+? WHERE uuid=? AND balance<=?")) {
                        update.setLong(1,award); update.setString(2,uuid.toString()); update.setLong(3,Long.MAX_VALUE-award);
                        if(update.executeUpdate()!=1) throw new IllegalStateException("Profile not found or balance full");
                    }
                    try (PreparedStatement insert = connection.prepareStatement(
                            "INSERT INTO nx_economy_transactions(player_uuid,amount,transaction_type,description) VALUES (?,?,'DEPOSIT','FARM_HARVEST')")) {
                        insert.setString(1,uuid.toString()); insert.setLong(2,award); insert.executeUpdate();
                    }
                }
                connection.commit();
            } catch (Exception e) { connection.rollback(); throw e; }
            finally { connection.setAutoCommit(true); }
            result.complete(award);
        }).exceptionally(e -> { result.completeExceptionally(unwrap(e)); return null; });
        return result;
    }

    private Optional<PlayerProfile> readProfile(java.sql.Connection connection, UUID uuid) throws SQLException {
        try (PreparedStatement query = connection.prepareStatement("""
                SELECT uuid, last_known_name, balance, kills, deaths, first_seen, last_seen
                FROM nx_players WHERE uuid = ?
                """)) {
            query.setString(1, uuid.toString());
            try (ResultSet row = query.executeQuery()) {
                if (!row.next()) return Optional.empty();
                return Optional.of(new PlayerProfile(
                        UUID.fromString(row.getString("uuid")),
                        row.getString("last_known_name"),
                        row.getLong("balance"),
                        row.getLong("kills"),
                        row.getLong("deaths"),
                        Instant.parse(row.getString("first_seen")),
                        Instant.parse(row.getString("last_seen"))
                ));
            }
        }
    }

    private Throwable unwrap(Throwable error) {
        return error instanceof CompletionException && error.getCause() != null
                ? error.getCause() : error;
    }
}
