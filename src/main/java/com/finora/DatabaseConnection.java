package com.finora;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * Manages JDBC connections to the existing Finora MySQL database.
 * Configuration is read from DB_URL, DB_USER, and DB_PASSWORD environment variables.
 */
public class DatabaseConnection {
    private static final String DEFAULT_URL = "jdbc:mysql://localhost:3306/finora";
    private static final String DEFAULT_USER = "root";
    private static final String DEFAULT_PASSWORD = "";

    private final String url;
    private final String user;
    private final String password;

    public DatabaseConnection(String url, String user, String password) {
        this.url = url;
        this.user = user;
        this.password = password;
    }

    public static DatabaseConnection fromEnv() {
        String url = envOrDefault("DB_URL", DEFAULT_URL);
        String user = envOrDefault("DB_USER", DEFAULT_USER);
        String password = System.getenv().getOrDefault("DB_PASSWORD", DEFAULT_PASSWORD);
        return new DatabaseConnection(url, user, password);
    }

    private static String envOrDefault(String key, String fallback) {
        String value = System.getenv(key);
        return (value == null || value.isBlank()) ? fallback : value.trim();
    }

    public Connection getConnection() throws SQLException {
        return DriverManager.getConnection(url, user, password);
    }

    /**
     * Verifies connectivity to MySQL and confirms the existing transactions table is readable.
     * Does not create or modify the database or any table.
     *
     * @return current row count in the transactions table
     */
    public long verifyConnection() throws SQLException {
        String sql = "SELECT COUNT(*) FROM transactions";
        try (Connection conn = getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql);
             ResultSet rs = stmt.executeQuery()) {
            rs.next();
            return rs.getLong(1);
        }
    }

    public String getUrl() {
        return url;
    }

    public String getUser() {
        return user;
    }
}
