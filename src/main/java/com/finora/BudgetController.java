package com.finora;

import io.javalin.Javalin;
import io.javalin.http.Context;

import java.sql.SQLException;
import java.util.Map;

/**
 * Registers HTTP API routes for category budgets and Smart Spending Alerts.
 */
public class BudgetController {
    private final BudgetDAO dao;

    public BudgetController(BudgetDAO dao) {
        this.dao = dao;
    }

    public void registerRoutes(Javalin app) {
        app.before("/api/budgets", ctx -> {
            if ("POST".equals(ctx.method().name())) {
                requireJson(ctx);
            }
        });
        app.before("/api/budgets/*", ctx -> {
            if ("PUT".equals(ctx.method().name())) {
                requireJson(ctx);
            }
        });

        app.get("/api/budgets", this::list);
        app.post("/api/budgets", this::create);
        app.put("/api/budgets/{id}", this::update);
        app.delete("/api/budgets/{id}", this::delete);
        app.get("/api/alerts", this::alerts);

        app.exception(BudgetDAO.DuplicateBudgetException.class, (e, ctx) ->
                ctx.status(409).json(Map.of("message", e.getMessage()))
        );
    }

    private void list(Context ctx) throws SQLException {
        ctx.json(dao.findAll(AuthController.currentUserId(ctx)));
    }

    private void create(Context ctx) throws SQLException {
        long userId = AuthController.currentUserId(ctx);
        CategoryBudget budget = ctx.bodyAsClass(CategoryBudget.class);
        budget.validate();
        CategoryBudget created = dao.create(userId, budget);
        ctx.status(201).json(Map.of(
                "id", created.id(),
                "message", "Budget saved"
        ));
    }

    private void update(Context ctx) throws SQLException {
        long userId = AuthController.currentUserId(ctx);
        long id = Long.parseLong(ctx.pathParam("id"));
        CategoryBudget budget = ctx.bodyAsClass(CategoryBudget.class);
        budget.validate();
        boolean found = dao.update(userId, id, budget);
        ctx.status(found ? 200 : 404).json(Map.of(
                "message", found ? "Budget updated" : "Budget not found."
        ));
    }

    private void delete(Context ctx) throws SQLException {
        long userId = AuthController.currentUserId(ctx);
        long id = Long.parseLong(ctx.pathParam("id"));
        boolean found = dao.delete(userId, id);
        ctx.status(found ? 200 : 404).json(Map.of(
                "message", found ? "Budget deleted" : "Budget not found."
        ));
    }

    private void alerts(Context ctx) throws SQLException {
        long userId = AuthController.currentUserId(ctx);
        String month = ctx.queryParam("month");
        ctx.json(dao.getSpendingAlerts(userId, month));
    }

    private void requireJson(Context ctx) {
        String contentType = ctx.contentType();
        if (contentType == null || !contentType.toLowerCase().startsWith("application/json")) {
            throw new IllegalArgumentException("Send JSON with Content-Type: application/json.");
        }
    }
}
