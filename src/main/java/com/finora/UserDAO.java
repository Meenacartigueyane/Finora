package com.finora;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;

/**
 * Data Access Object (DAO) for users, server-side sessions, and idempotent
 * multi-user schema migration (preserving existing transactions and budgets).
 */
public class UserDAO {
    private static final int MYSQL_DUPLICATE_KEY = 1062;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private static final String CREATE_USERS_SQL =
            "CREATE TABLE IF NOT EXISTS users (" +
            "    id BIGINT AUTO_INCREMENT PRIMARY KEY," +
            "    name VARCHAR(100) NOT NULL," +
            "    email VARCHAR(255) NOT NULL UNIQUE," +
            "    password_hash VARCHAR(100) NOT NULL," +
            "    role VARCHAR(20) NOT NULL DEFAULT 'USER'," +
            "    is_active BOOLEAN NOT NULL DEFAULT TRUE," +
            "    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP" +
            ")";

    private static final String CREATE_SESSIONS_SQL =
            "CREATE TABLE IF NOT EXISTS user_sessions (" +
            "    token_hash CHAR(64) PRIMARY KEY," +
            "    user_id BIGINT NOT NULL," +
            "    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP," +
            "    expires_at DATETIME NOT NULL," +
            "    INDEX idx_sessions_user (user_id)," +
            "    INDEX idx_sessions_expires (expires_at)," +
            "    CONSTRAINT fk_sessions_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE" +
            ")";

    private static final String CREATE_TRANSACTIONS_SQL =
            "CREATE TABLE IF NOT EXISTS transactions (" +
            "    id BIGINT AUTO_INCREMENT PRIMARY KEY," +
            "    user_id BIGINT NULL," +
            "    type ENUM('INCOME', 'EXPENSE') NOT NULL," +
            "    amount DECIMAL(12, 2) NOT NULL CHECK (amount > 0)," +
            "    category VARCHAR(30) NOT NULL," +
            "    tx_date DATE NOT NULL," +
            "    note VARCHAR(200) NOT NULL DEFAULT ''," +
            "    INDEX idx_date (tx_date)," +
            "    INDEX idx_transactions_user_date (user_id, tx_date)," +
            "    CONSTRAINT fk_transactions_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE" +
            ")";

    private final DatabaseConnection db;

    public UserDAO(DatabaseConnection db) {
        this.db = db;
    }

    /**
     * Ensures users, user_sessions, and transactions exist and safely adds user_id columns,
     * indexes, and foreign keys to existing transactions and category_budgets tables without
     * dropping or deleting any existing records.
     */
    public void ensureSchema() throws SQLException {
        try (Connection conn = db.getConnection()) {
            execute(conn, CREATE_USERS_SQL);
            migrateUsersTable(conn);
            execute(conn, CREATE_SESSIONS_SQL);
            execute(conn, CREATE_TRANSACTIONS_SQL);
            migrateTransactionsTable(conn);
            migrateCategoryBudgetsTable(conn);
            deleteExpiredSessions(conn);
        }
    }

    private void migrateUsersTable(Connection conn) throws SQLException {
        if (!tableExists(conn, "users")) {
            return;
        }
        if (!columnExists(conn, "users", "role")) {
            execute(conn, "ALTER TABLE users ADD COLUMN role VARCHAR(20) NOT NULL DEFAULT 'USER'");
        }
        if (!columnExists(conn, "users", "is_active")) {
            execute(conn, "ALTER TABLE users ADD COLUMN is_active BOOLEAN NOT NULL DEFAULT TRUE");
        }
    }

    private void migrateTransactionsTable(Connection conn) throws SQLException {
        if (!tableExists(conn, "transactions")) {
            return;
        }
        if (!columnExists(conn, "transactions", "user_id")) {
            execute(conn, "ALTER TABLE transactions ADD COLUMN user_id BIGINT NULL");
        }
        if (!indexExists(conn, "transactions", "idx_transactions_user_date")) {
            execute(conn, "ALTER TABLE transactions ADD INDEX idx_transactions_user_date (user_id, tx_date)");
        }
        if (!foreignKeyExists(conn, "transactions", "fk_transactions_user")) {
            execute(conn,
                    "ALTER TABLE transactions ADD CONSTRAINT fk_transactions_user " +
                    "FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE");
        }
    }

    private void migrateCategoryBudgetsTable(Connection conn) throws SQLException {
        if (!tableExists(conn, "category_budgets")) {
            return;
        }
        if (!columnExists(conn, "category_budgets", "user_id")) {
            execute(conn, "ALTER TABLE category_budgets ADD COLUMN user_id BIGINT NULL");
        }

        // Replace any old single-column UNIQUE index on `category` with UNIQUE(user_id, category).
        String oldUniqueIndex = findSingleColumnUniqueIndex(conn, "category_budgets", "category");
        if (oldUniqueIndex != null) {
            execute(conn, "ALTER TABLE category_budgets DROP INDEX `" + oldUniqueIndex.replace("`", "") + "`");
        }
        if (!indexExists(conn, "category_budgets", "uq_budgets_user_category")) {
            execute(conn, "ALTER TABLE category_budgets ADD UNIQUE KEY uq_budgets_user_category (user_id, category)");
        }
        if (!foreignKeyExists(conn, "category_budgets", "fk_budgets_user")) {
            execute(conn,
                    "ALTER TABLE category_budgets ADD CONSTRAINT fk_budgets_user " +
                    "FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE");
        }
    }

    public User createUser(String name, String normalizedEmail, String passwordHash) throws SQLException {
        String sql = "INSERT INTO users (name, email, password_hash, role, is_active) VALUES (?, ?, ?, 'USER', TRUE)";
        try (Connection conn = db.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            stmt.setString(1, name);
            stmt.setString(2, normalizedEmail);
            stmt.setString(3, passwordHash);
            stmt.executeUpdate();

            long id = 0;
            try (ResultSet keys = stmt.getGeneratedKeys()) {
                if (keys.next()) {
                    id = keys.getLong(1);
                }
            }
            return new User(id, name, normalizedEmail, User.ROLE_USER, true);
        } catch (SQLIntegrityConstraintViolationException e) {
            throw new DuplicateEmailException();
        } catch (SQLException e) {
            if (e.getErrorCode() == MYSQL_DUPLICATE_KEY) {
                throw new DuplicateEmailException();
            }
            throw e;
        }
    }

    public Optional<UserWithPassword> findByEmail(String normalizedEmail) throws SQLException {
        String sql = "SELECT id, name, email, password_hash, role, is_active FROM users WHERE email = ?";
        try (Connection conn = db.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, normalizedEmail);
            try (ResultSet rs = stmt.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                User user = new User(
                        rs.getLong("id"),
                        rs.getString("name"),
                        rs.getString("email"),
                        rs.getString("role"),
                        rs.getBoolean("is_active")
                );
                return Optional.of(new UserWithPassword(user, rs.getString("password_hash")));
            }
        }
    }

    public String createSession(long userId, Instant expiresAt) throws SQLException {
        String rawToken = generateToken();
        String tokenHash = sha256Hex(rawToken);
        String sql = "INSERT INTO user_sessions (token_hash, user_id, expires_at) VALUES (?, ?, ?)";

        try (Connection conn = db.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, tokenHash);
            stmt.setLong(2, userId);
            stmt.setTimestamp(3, Timestamp.from(expiresAt));
            stmt.executeUpdate();
        }
        return rawToken;
    }

    public Optional<User> findUserBySessionToken(String rawToken) throws SQLException {
        if (rawToken == null || rawToken.isBlank()) {
            return Optional.empty();
        }
        String tokenHash = sha256Hex(rawToken);
        String sql =
                "SELECT u.id, u.name, u.email, u.role, u.is_active " +
                "FROM user_sessions s " +
                "JOIN users u ON u.id = s.user_id " +
                "WHERE s.token_hash = ? AND s.expires_at > ? AND u.role = 'USER' AND u.is_active = TRUE";

        try (Connection conn = db.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, tokenHash);
            stmt.setTimestamp(2, Timestamp.from(Instant.now()));
            try (ResultSet rs = stmt.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                return Optional.of(new User(
                        rs.getLong("id"),
                        rs.getString("name"),
                        rs.getString("email"),
                        rs.getString("role"),
                        rs.getBoolean("is_active")
                ));
            }
        }
    }

    public void deleteSession(String rawToken) throws SQLException {
        if (rawToken == null || rawToken.isBlank()) {
            return;
        }
        String sql = "DELETE FROM user_sessions WHERE token_hash = ?";
        try (Connection conn = db.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, sha256Hex(rawToken));
            stmt.executeUpdate();
        }
    }

    private void deleteExpiredSessions(Connection conn) throws SQLException {
        String sql = "DELETE FROM user_sessions WHERE expires_at <= ?";
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setTimestamp(1, Timestamp.from(Instant.now()));
            stmt.executeUpdate();
        }
    }

    private void execute(Connection conn, String sql) throws SQLException {
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.execute();
        }
    }

    private boolean tableExists(Connection conn, String table) throws SQLException {
        String sql = "SELECT 1 FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ?";
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, table);
            try (ResultSet rs = stmt.executeQuery()) {
                return rs.next();
            }
        }
    }

    private boolean columnExists(Connection conn, String table, String column) throws SQLException {
        String sql = "SELECT 1 FROM information_schema.COLUMNS " +
                     "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND COLUMN_NAME = ?";
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, table);
            stmt.setString(2, column);
            try (ResultSet rs = stmt.executeQuery()) {
                return rs.next();
            }
        }
    }

    private boolean indexExists(Connection conn, String table, String indexName) throws SQLException {
        String sql = "SELECT 1 FROM information_schema.STATISTICS " +
                     "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND INDEX_NAME = ?";
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, table);
            stmt.setString(2, indexName);
            try (ResultSet rs = stmt.executeQuery()) {
                return rs.next();
            }
        }
    }

    private String findSingleColumnUniqueIndex(Connection conn, String table, String column) throws SQLException {
        String sql =
                "SELECT s.INDEX_NAME " +
                "FROM information_schema.STATISTICS s " +
                "WHERE s.TABLE_SCHEMA = DATABASE() AND s.TABLE_NAME = ? " +
                "  AND s.NON_UNIQUE = 0 AND s.INDEX_NAME <> 'PRIMARY' " +
                "GROUP BY s.INDEX_NAME " +
                "HAVING COUNT(*) = 1 AND MAX(s.COLUMN_NAME) = ?";
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, table);
            stmt.setString(2, column);
            try (ResultSet rs = stmt.executeQuery()) {
                return rs.next() ? rs.getString("INDEX_NAME") : null;
            }
        }
    }

    private boolean foreignKeyExists(Connection conn, String table, String constraintName) throws SQLException {
        String sql = "SELECT 1 FROM information_schema.TABLE_CONSTRAINTS " +
                     "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? " +
                     "AND CONSTRAINT_NAME = ? AND CONSTRAINT_TYPE = 'FOREIGN KEY'";
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, table);
            stmt.setString(2, constraintName);
            try (ResultSet rs = stmt.executeQuery()) {
                return rs.next();
            }
        }
    }

    static String generateToken() {
        byte[] bytes = new byte[32];
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String sha256Hex(String value) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available.", e);
        }
    }

    public record UserWithPassword(User user, String passwordHash) {}

    public static class DuplicateEmailException extends RuntimeException {
        public DuplicateEmailException() {
            super("An account with this email already exists.");
        }
    }
}
