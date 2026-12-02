// Copyright (c) 2026 gortex — https://gortex.xyz — https://gortex.xyz/gmcplugins
// SPDX-License-Identifier: GPL-3.0-only
// gortex | https://g-world.fun

package xyz.gortex.gmcplugins.staffmode.paper;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;
import xyz.gortex.gmcplugins.core.data.DatabaseDefinition;
import xyz.gortex.gmcplugins.core.data.DatabaseOptions;
import xyz.gortex.gmcplugins.core.data.DatabaseRegistration;
import xyz.gortex.gmcplugins.core.data.DatabaseService;
import xyz.gortex.gmcplugins.core.data.DatabaseSession;
import xyz.gortex.gmcplugins.core.data.MigrationScript;
import xyz.gortex.gmcplugins.core.data.SqlDialect;

final class StaffReservationStore {
    private static final String TABLE = "staff_reservation";
    private static final DatabaseOptions TIMEOUT = DatabaseOptions.defaults().withTimeout(Duration.ofSeconds(5));
    private static final long EXPIRY_MARGIN_MILLIS = 5000;
    private final DatabaseService database;
    private final DatabaseDefinition definition;
    private final Logger logger;
    private CompletableFuture<DatabaseRegistration> opening;
    private DatabaseRegistration storage;
    private long openedAt;
    private boolean attempted;

    StaffReservationStore(DatabaseService database, String profile, Logger logger) {
        this.database = database;
        this.definition = definition(profile);
        this.logger = logger;
    }

    boolean ready() {
        if (storage != null) {
            return true;
        }
        if (opening != null && opening.isDone()) {
            try {
                storage = opening.join();
                return true;
            } catch (CompletionException | CancellationException failure) {
                logger.warning("SQL-хранилище сессий G-StaffMode недоступно.");
            } finally {
                opening = null;
            }
        }
        long now = System.nanoTime();
        if (opening == null && (!attempted || now - openedAt >= TimeUnit.SECONDS.toNanos(10))) {
            attempted = true;
            openedAt = now;
            opening = database.open(definition).toCompletableFuture();
        }
        return false;
    }

    CompletableFuture<Boolean> reserve(UUID player, UUID token, int seconds) {
        return storage.transaction(db -> acquire(db, player, token, seconds), TIMEOUT).toCompletableFuture();
    }

    void release(UUID player, UUID token) {
        storage.transaction(db -> { remove(db, player, token); return null; }, TIMEOUT)
                .exceptionally(failure -> {
                    logger.warning("SQL-освобождение G-StaffMode не подтверждено. Резерв истечёт по таймеру.");
                    return null;
                });
    }

    void close(CompletableFuture<?>... pending) {
        if (opening != null) {
            opening.thenAccept(DatabaseRegistration::close);
        }
        if (storage != null) {
            DatabaseRegistration registration = storage;
            CompletableFuture.allOf(pending).whenComplete((value, error) -> registration.close());
        }
    }

    static DatabaseDefinition definition(String profile) {
        Map<SqlDialect, String> scripts = new EnumMap<>(SqlDialect.class);
        String create = "CREATE TABLE gstaffmode_staff_reservation ("
                + "player_id VARCHAR(36) PRIMARY KEY, token VARCHAR(36) NOT NULL, expires_ms BIGINT NOT NULL)";
        scripts.put(SqlDialect.POSTGRESQL, create);
        scripts.put(SqlDialect.SQLITE, create);
        scripts.put(SqlDialect.MYSQL, create + " ENGINE=InnoDB");
        scripts.put(SqlDialect.MARIADB, create + " ENGINE=InnoDB");
        return DatabaseDefinition.builder("gstaffmode").profile(profile)
                .migration(1, "Резервирование сессий", MigrationScript.perDialect(scripts))
                .build();
    }

    static boolean acquire(DatabaseSession db, UUID player, UUID token, int seconds) throws SQLException {
        long now = databaseTime(db);
        String table = db.table(TABLE);
        try (PreparedStatement expire = db.connection().prepareStatement("DELETE FROM " + table
                + " WHERE player_id = ? AND expires_ms <= ?")) {
            expire.setString(1, player.toString());
            expire.setLong(2, now);
            expire.executeUpdate();
        }
        String onConflict = db.dialect() == SqlDialect.POSTGRESQL || db.dialect() == SqlDialect.SQLITE
                ? " ON CONFLICT (player_id) DO NOTHING" : " ON DUPLICATE KEY UPDATE token = token";
        try (PreparedStatement insert = db.connection().prepareStatement("INSERT INTO " + table
                + " (player_id, token, expires_ms) VALUES (?, ?, ?)" + onConflict)) {
            insert.setString(1, player.toString());
            insert.setString(2, token.toString());
            insert.setLong(3, now + TimeUnit.SECONDS.toMillis(seconds) + EXPIRY_MARGIN_MILLIS);
            insert.executeUpdate();
        }
        try (PreparedStatement query = db.connection().prepareStatement("SELECT token FROM " + table
                + " WHERE player_id = ?")) {
            query.setString(1, player.toString());
            try (ResultSet row = query.executeQuery()) {
                return row.next() && token.toString().equals(row.getString(1));
            }
        }
    }

    static void remove(DatabaseSession db, UUID player, UUID token) throws SQLException {
        try (PreparedStatement delete = db.connection().prepareStatement("DELETE FROM " + db.table(TABLE)
                + " WHERE player_id = ? AND token = ?")) {
            delete.setString(1, player.toString());
            delete.setString(2, token.toString());
            delete.executeUpdate();
        }
    }

    private static long databaseTime(DatabaseSession db) throws SQLException {
        String sql;
        switch (db.dialect()) {
            case POSTGRESQL: sql = "SELECT FLOOR(EXTRACT(EPOCH FROM clock_timestamp()) * 1000)"; break;
            case SQLITE: sql = "SELECT CAST((julianday('now') - 2440587.5) * 86400000 AS INTEGER)"; break;
            default: sql = "SELECT FLOOR(UNIX_TIMESTAMP(CURRENT_TIMESTAMP(3)) * 1000)";
        }
        try (Statement query = db.connection().createStatement(); ResultSet row = query.executeQuery(sql)) {
            if (!row.next()) {
                throw new SQLException("Пустой ответ часов SQL.");
            }
            return row.getLong(1);
        }
    }
}
