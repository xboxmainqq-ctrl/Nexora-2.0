package ru.nexora.players.storage;
import ru.nexora.database.migration.DatabaseMigration;
import java.sql.*;
public final class GameplaySchemaMigration implements DatabaseMigration {
 public int version(){return 3;}
 public String description(){return "Gameplay wallets, farm quests, case history and cosmetics";}
 public void apply(Connection c)throws Exception{
  try(Statement s=c.createStatement()){
   s.executeUpdate("CREATE TABLE IF NOT EXISTS nx_gameplay_wallet(uuid TEXT PRIMARY KEY, coins INTEGER NOT NULL DEFAULT 0 CHECK(coins>=0), keys INTEGER NOT NULL DEFAULT 0 CHECK(keys>=0))");
   s.executeUpdate("CREATE TABLE IF NOT EXISTS nx_farmer_day(uuid TEXT NOT NULL, day TEXT NOT NULL, crops INTEGER NOT NULL DEFAULT 0, claimed INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(uuid,day))");
   s.executeUpdate("CREATE TABLE IF NOT EXISTS nx_case_history(id TEXT PRIMARY KEY, uuid TEXT NOT NULL, reward TEXT NOT NULL, created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP)");
   s.executeUpdate("CREATE TABLE IF NOT EXISTS nx_cosmetics(uuid TEXT NOT NULL, sku TEXT NOT NULL, claimed INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(uuid,sku))");
  }
 }
}
