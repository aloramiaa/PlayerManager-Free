package dev.aloramia.playermanager.db;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.concurrent.locks.ReentrantLock;

public final class Database implements AutoCloseable {

    private static final List<Migration> MIGRATIONS = List.of(
            new Migration(1, "db/migrations/V1__initial.sql"),
            new Migration(2, "db/migrations/V2__moderation.sql"),
            new Migration(3, "db/migrations/V3__actions.sql"),
            new Migration(4, "db/migrations/V4__inventory.sql"),
            new Migration(5, "db/migrations/V5__stats.sql"),
            new Migration(6, "db/migrations/V6__staff_reports_chat.sql"),
            new Migration(7, "db/migrations/V7__api_tokens.sql"),
            new Migration(8, "db/migrations/V8__skin_history.sql")
    );

    private final Connection connection;
    private final ReentrantLock lock = new ReentrantLock();

    public Database(Path file) throws SQLException {
        try {
            Files.createDirectories(file.toAbsolutePath().getParent());
        } catch (IOException e) {
            throw new SQLException("Could not create the data directory", e);
        }

        try {
            Class.forName("org.sqlite.JDBC");
        } catch (ClassNotFoundException e) {
            throw new SQLException("SQLite driver is missing", e);
        }

        this.connection = DriverManager.getConnection("jdbc:sqlite:" + file.toAbsolutePath());
        configure();
    }

    private void configure() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("PRAGMA journal_mode = WAL");
            statement.execute("PRAGMA synchronous = NORMAL");
            statement.execute("PRAGMA foreign_keys = ON");
            statement.execute("PRAGMA busy_timeout = 5000");
        }
    }

    public <T> T with(SqlFunction<T> action) {
        lock.lock();
        try {
            return action.apply(connection);
        } catch (SQLException e) {
            throw new DatabaseException(e);
        } finally {
            lock.unlock();
        }
    }

    public void transaction(SqlConsumer action) {
        lock.lock();
        try {
            boolean previousAutoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
            try {
                action.accept(connection);
                connection.commit();
            } catch (SQLException | RuntimeException e) {
                connection.rollback();
                throw e;
            } finally {
                connection.setAutoCommit(previousAutoCommit);
            }
        } catch (SQLException e) {
            throw new DatabaseException(e);
        } finally {
            lock.unlock();
        }
    }

    public void migrate() {
        int currentVersion = with(connection -> {
            try (Statement statement = connection.createStatement();
                 ResultSet result = statement.executeQuery("PRAGMA user_version")) {
                return result.next() ? result.getInt(1) : 0;
            }
        });

        for (Migration migration : MIGRATIONS) {
            if (migration.version() <= currentVersion) {
                continue;
            }

            String script = loadScript(migration.resource());
            List<String> statements = SqlScript.split(script);

            lock.lock();
            try {
                boolean previousAutoCommit = connection.getAutoCommit();
                connection.setAutoCommit(false);
                try (Statement statement = connection.createStatement()) {
                    for (String sql : statements) {
                        statement.executeUpdate(sql);
                    }
                    statement.execute("PRAGMA user_version = " + migration.version());
                    connection.commit();
                } catch (SQLException e) {
                    connection.rollback();
                    throw e;
                } finally {
                    connection.setAutoCommit(previousAutoCommit);
                }
            } catch (SQLException e) {
                throw new DatabaseException("Migration " + migration.version() + " failed", e);
            } finally {
                lock.unlock();
            }
        }
    }

    private static String loadScript(String resource) {
        ClassLoader loader = Database.class.getClassLoader();
        try (InputStream stream = loader.getResourceAsStream(resource)) {
            if (stream == null) {
                throw new DatabaseException("Missing migration resource: " + resource);
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new DatabaseException("Could not read migration " + resource, e);
        }
    }

    @Override
    public void close() {
        lock.lock();
        try {
            if (!connection.isClosed()) {
                connection.close();
            }
        } catch (SQLException ignored) {
            // Nothing useful to do while shutting down.
        } finally {
            lock.unlock();
        }
    }

    private record Migration(int version, String resource) {
    }
}
