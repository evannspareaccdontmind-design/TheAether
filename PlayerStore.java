package com.aether.plugin.data;

import com.aether.plugin.rank.Rank;
import java.io.File;
import java.sql.*;
import java.util.*;

public final class PlayerStore implements AutoCloseable {
    private final Connection connection;
    public PlayerStore(File file) throws SQLException {
        connection = DriverManager.getConnection("jdbc:sqlite:" + file.getAbsolutePath());
        try (Statement s = connection.createStatement()) {
            s.executeUpdate("CREATE TABLE IF NOT EXISTS players(uuid TEXT PRIMARY KEY, rank TEXT NOT NULL, initiated INTEGER NOT NULL DEFAULT 0)");
        }
    }
    public synchronized Rank getRank(UUID uuid) throws SQLException {
        try (PreparedStatement p = connection.prepareStatement("SELECT rank FROM players WHERE uuid=?")) {
            p.setString(1, uuid.toString()); try (ResultSet r = p.executeQuery()) { return r.next() ? Rank.parse(r.getString(1)).orElse(Rank.SERVANT) : Rank.SERVANT; }
        }
    }
    public synchronized void setRank(UUID uuid, Rank rank) throws SQLException {
        try (PreparedStatement p = connection.prepareStatement("INSERT INTO players(uuid,rank) VALUES(?,?) ON CONFLICT(uuid) DO UPDATE SET rank=excluded.rank")) { p.setString(1, uuid.toString()); p.setString(2, rank.name()); p.executeUpdate(); }
    }
    public synchronized boolean isKnown(UUID uuid) throws SQLException {
        try (PreparedStatement p = connection.prepareStatement("SELECT 1 FROM players WHERE uuid=?")) { p.setString(1, uuid.toString()); try (ResultSet r=p.executeQuery()) { return r.next(); } }
    }
    @Override public void close() throws SQLException { connection.close(); }
}
