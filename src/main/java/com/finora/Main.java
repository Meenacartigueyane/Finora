package com.finora;

import io.javalin.Javalin;

import java.sql.SQLException;
import java.util.Arrays;

/**
 * Entry point for the Finora Personal Finance Tracker backend server.
 */
public class Main {
    private static final String DEFAULT_HOST = "127.0.0.1";
    private static final int DEFAULT_PORT = 7070;

    public static void main(String[] args) {
        DatabaseConnection db = DatabaseConnection.fromEnv();
        boolean checkOnly = Arrays.asList(args).contains("--check-db");

        try {
            long rowCount = db.verifyConnection();
            System.out.println("Connected to MySQL successfully: " + db.getUrl()
                    + " (transactions rows: " + rowCount + ")");
        } catch (SQLException e) {
            System.err.println("Failed to connect to MySQL at " + db.getUrl() + " as user '" + db.getUser() + "'.");
            System.err.println("Error (" + e.getErrorCode() + "): " + e.getMessage());
            System.err.println("Check that MySQL is running and DB_URL, DB_USER, DB_PASSWORD are set correctly.");
            System.exit(1);
        }

        if (checkOnly) {
            return;
        }

        String host = envOrDefault("HOST", DEFAULT_HOST);
        int port = Integer.parseInt(envOrDefault("PORT", String.valueOf(DEFAULT_PORT)));

        UserDAO userDao = new UserDAO(db);
        TransactionDAO dao = new TransactionDAO(db);
        BudgetDAO budgetDao = new BudgetDAO(db);
        try {
            // Order matters: users must exist first; existing tables are migrated safely.
            userDao.ensureSchema();
            budgetDao.ensureTableExists();
        } catch (SQLException e) {
            System.err.println("Failed to verify or migrate database schema.");
            System.err.println("Error (" + e.getErrorCode() + "): " + e.getMessage());
            System.exit(1);
        }

        boolean secureCookie = Boolean.parseBoolean(envOrDefault("COOKIE_SECURE", "false"));
        AuthController authController = new AuthController(userDao, secureCookie);
        TransactionController controller = new TransactionController(dao, db);
        BudgetController budgetController = new BudgetController(budgetDao);
        ReportController reportController = new ReportController(dao, budgetDao, new ReportPdfGenerator());

        Javalin app = Javalin.create(config -> config.staticFiles.add("/public"));
        // Register auth middleware first so every protected /api/* route requires a valid session.
        authController.registerRoutes(app);
        controller.registerRoutes(app);
        budgetController.registerRoutes(app);
        reportController.registerRoutes(app);
        app.start(host, port);

        System.out.println("Finora server running at http://" + host + ":" + port);
        System.out.println("Database health check: http://" + host + ":" + port + "/api/health");
    }

    private static String envOrDefault(String key, String fallback) {
        String value = System.getenv(key);
        return (value == null || value.isBlank()) ? fallback : value.trim();
    }
}
