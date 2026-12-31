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
     * Verifies connectivity and credentials against MySQL without requiring any
     * tables to exist yet and without creating or modifying any data.
     */
    public void verifyConnection() throws SQLException {
        try (Connection conn = getConnection();
             PreparedStatement stmt = conn.prepareStatement("SELECT 1");
             ResultSet rs = stmt.executeQuery()) {
            rs.next();
        }
    }

    /**
     * Returns a log-safe JDBC URL with any embedded credentials or query string stripped.
     */
    public String getSafeUrl() {
        String safe = url;
        int queryIdx = safe.indexOf('?');
        if (queryIdx >= 0) {
            safe = safe.substring(0, queryIdx);
        }
        safe = safe.replaceAll("//[^/@]+@", "//");
        return safe;
    }

    public String getUrl() {
        return url;
    }

    public String getUser() {
        return user;
    }
}
