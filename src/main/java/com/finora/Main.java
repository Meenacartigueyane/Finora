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

        // 1. Verify database connectivity first (SELECT 1 works on a fresh, empty database).
        try {
            db.verifyConnection();
            System.out.println("Connected to MySQL successfully: " + db.getSafeUrl());
        } catch (SQLException e) {
            System.err.println("Failed to connect to MySQL at " + db.getSafeUrl() + " as user '" + db.getUser() + "'.");
            System.err.println("Error (" + e.getErrorCode() + "): " + e.getMessage());
            System.err.println("Check that MySQL is running and DB_URL, DB_USER, DB_PASSWORD are set correctly.");
            System.exit(1);
        }

        if (checkOnly) {
            return;
        }

        String host = envOrDefault("HOST", DEFAULT_HOST);
        int port = parsePort(envOrDefault("PORT", String.valueOf(DEFAULT_PORT)));

        // 2. Ensure all required tables exist and safely migrate legacy tables without deleting data.
        UserDAO userDao = new UserDAO(db);
        TransactionDAO dao = new TransactionDAO(db);
        BudgetDAO budgetDao = new BudgetDAO(db);
        AdminDAO adminDao = new AdminDAO(db);
        AdminAuthService adminAuthService = new AdminAuthService(adminDao);
        try {
            userDao.ensureSchema();
            budgetDao.ensureTableExists();
            adminAuthService.initializeFromEnv();
            System.out.println("Database schema verified.");
        } catch (SQLException | IllegalArgumentException | IllegalStateException e) {
            System.err.println("Failed to verify schema or initialize admin account.");
            System.err.println("Error: " + e.getMessage());
            System.exit(1);
        }

        // 3. Start web server and register auth middleware before all protected API routes.
        boolean secureCookie = Boolean.parseBoolean(envOrDefault("COOKIE_SECURE", "false"));
        AuthController authController = new AuthController(userDao, secureCookie);
        AdminController adminController = new AdminController(adminDao, adminAuthService, userDao, secureCookie);
        TransactionController controller = new TransactionController(dao, db);
        BudgetController budgetController = new BudgetController(budgetDao);
        ReportController reportController = new ReportController(dao, budgetDao, new ReportPdfGenerator());

        Javalin app = Javalin.create(config -> config.staticFiles.add("/public"));
        authController.registerRoutes(app);
        adminController.registerRoutes(app);
        controller.registerRoutes(app);
        budgetController.registerRoutes(app);
        reportController.registerRoutes(app);
        app.start(host, port);

        System.out.println("Finora server running at http://" + host + ":" + port
                + " (COOKIE_SECURE=" + secureCookie + ")");
        System.out.println("Admin portal: http://" + host + ":" + port + "/admin-login.html");
        System.out.println("Database health check: http://" + host + ":" + port + "/api/health");
    }

    private static int parsePort(String value) {
        try {
            int port = Integer.parseInt(value);
            if (port < 1 || port > 65535) {
                throw new IllegalArgumentException("PORT out of range: " + port);
            }
            return port;
        } catch (Exception e) {
            System.err.println("Invalid PORT value '" + value + "'. Must be a number between 1 and 65535.");
            System.exit(1);
            return DEFAULT_PORT;
        }
    }

    private static String envOrDefault(String key, String fallback) {
        String value = System.getenv(key);
        return (value == null || value.isBlank()) ? fallback : value.trim();
    }
}
