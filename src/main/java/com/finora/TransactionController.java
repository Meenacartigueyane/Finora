package com.finora;

import io.javalin.Javalin;
import io.javalin.http.BadRequestResponse;
import io.javalin.http.Context;

import java.sql.SQLException;
import java.time.YearMonth;
import java.util.Map;

/**
 * Registers HTTP API routes and exception handlers for Finora.
 */
public class TransactionController {
    private final TransactionDAO dao;
    private final DatabaseConnection db;

    public TransactionController(TransactionDAO dao, DatabaseConnection db) {
        this.dao = dao;
        this.db = db;
    }

    public void registerRoutes(Javalin app) {
        // Requiring JSON prevents cross-site form POST requests against this local API.
        app.before("/api/transactions", ctx -> {
            if ("POST".equals(ctx.method().name())) {
                requireJson(ctx);
            }
        });
        app.before("/api/transactions/*", ctx -> {
            if ("PUT".equals(ctx.method().name())) {
                requireJson(ctx);
            }
        });

        app.get("/api/health", this::health);
        app.get("/api/categories", ctx -> ctx.json(Transaction.CATEGORIES));
        app.get("/api/transactions", this::list);
        app.get("/api/summary", this::summary);
        app.post("/api/transactions", this::create);
        app.put("/api/transactions/{id}", this::update);
        app.delete("/api/transactions/{id}", this::delete);

        app.exception(IllegalArgumentException.class, (e, ctx) ->
                ctx.status(400).json(Map.of("message", e.getMessage()))
        );
        app.exception(NumberFormatException.class, (e, ctx) ->
                ctx.status(400).json(Map.of("message", "Invalid transaction ID."))
        );
        app.exception(BadRequestResponse.class, (e, ctx) ->
                ctx.status(400).json(Map.of("message", "Invalid request body. Check your input values."))
        );
        app.exception(SQLException.class, (e, ctx) -> {
            e.printStackTrace();
            ctx.status(500).json(Map.of("message", "Database error. Check that MySQL is running and credentials are correct."));
        });
        app.exception(Exception.class, (e, ctx) -> {
            e.printStackTrace();
            ctx.status(500).json(Map.of("message", "Server error. Check that MySQL is running."));
        });
    }

    private void health(Context ctx) {
        try {
            db.verifyConnection();
            ctx.json(Map.of(
                    "status", "ok",
                    "database", "connected"
            ));
        } catch (SQLException e) {
            ctx.status(503).json(Map.of(
                    "status", "error",
                    "database", "disconnected",
                    "message", "Database connection failed."
            ));
        }
    }

    private void list(Context ctx) throws SQLException {
        long userId = AuthController.currentUserId(ctx);
        ctx.json(dao.findAll(
                userId,
                ctx.queryParam("type"),
                ctx.queryParam("category"),
                ctx.queryParam("from"),
                ctx.queryParam("to")
        ));
    }

    private void summary(Context ctx) throws SQLException {
        long userId = AuthController.currentUserId(ctx);
        String month = ctx.queryParam("month");
        ctx.json(dao.summary(userId, month == null ? "" : month, YearMonth.now().toString()));
    }

    private void create(Context ctx) throws SQLException {
        long userId = AuthController.currentUserId(ctx);
        Transaction t = ctx.bodyAsClass(Transaction.class);
        t.validate();
        Transaction created = dao.create(userId, t);
        ctx.status(201).json(Map.of(
                "id", created.id(),
                "message", "Added"
        ));
    }

    private void update(Context ctx) throws SQLException {
        long userId = AuthController.currentUserId(ctx);
        long id = Long.parseLong(ctx.pathParam("id"));
        Transaction t = ctx.bodyAsClass(Transaction.class);
        t.validate();
        boolean found = dao.update(userId, id, t);
        ctx.status(found ? 200 : 404).json(Map.of(
                "message", found ? "Saved" : "Transaction not found."
        ));
    }

    private void delete(Context ctx) throws SQLException {
        long userId = AuthController.currentUserId(ctx);
        long id = Long.parseLong(ctx.pathParam("id"));
        boolean found = dao.delete(userId, id);
        ctx.status(found ? 200 : 404).json(Map.of(
                "message", found ? "Deleted" : "Transaction not found."
        ));
    }

    private void requireJson(Context ctx) {
        String contentType = ctx.contentType();
        if (contentType == null || !contentType.toLowerCase().startsWith("application/json")) {
            throw new IllegalArgumentException("Send JSON with Content-Type: application/json.");
        }
    }
}
