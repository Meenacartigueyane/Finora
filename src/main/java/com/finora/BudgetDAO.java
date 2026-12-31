package com.finora;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.sql.Statement;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Data Access Object (DAO) for monthly category budgets and spending alerts.
 * Only manages the category_budgets table and reads existing transactions.
 */
public class BudgetDAO {
    private static final int MYSQL_DUPLICATE_KEY = 1062;

    private static final String CREATE_TABLE_SQL =
            "CREATE TABLE IF NOT EXISTS category_budgets (" +
            "    id BIGINT AUTO_INCREMENT PRIMARY KEY," +
            "    user_id BIGINT NOT NULL," +
            "    category VARCHAR(30) NOT NULL," +
            "    monthly_limit DECIMAL(12, 2) NOT NULL CHECK (monthly_limit > 0)," +
            "    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP," +
            "    UNIQUE KEY uq_budgets_user_category (user_id, category)," +
            "    CONSTRAINT fk_budgets_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE" +
            ")";

    private final DatabaseConnection db;

    public BudgetDAO(DatabaseConnection db) {
        this.db = db;
    }

    /**
     * Ensures only the category_budgets table exists. Never alters or recreates transactions.
     */
    public void ensureTableExists() throws SQLException {
        try (Connection conn = db.getConnection();
             PreparedStatement stmt = conn.prepareStatement(CREATE_TABLE_SQL)) {
            stmt.execute();
        }
    }

    public List<CategoryBudget> findAll(long userId) throws SQLException {
        String sql = "SELECT id, category, monthly_limit FROM category_budgets WHERE user_id = ? ORDER BY category ASC";
        try (Connection conn = db.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setLong(1, userId);
            try (ResultSet rs = stmt.executeQuery()) {
                List<CategoryBudget> results = new ArrayList<>();
                while (rs.next()) {
                    results.add(new CategoryBudget(
                            rs.getLong("id"),
                            rs.getString("category"),
                            rs.getBigDecimal("monthly_limit")
                    ));
                }
                return results;
            }
        }
    }

    public CategoryBudget create(long userId, CategoryBudget budget) throws SQLException {
        String sql = "INSERT INTO category_budgets (user_id, category, monthly_limit) VALUES (?, ?, ?)";
        try (Connection conn = db.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            stmt.setLong(1, userId);
            stmt.setString(2, budget.category());
            stmt.setBigDecimal(3, budget.monthlyLimit());
            stmt.executeUpdate();

            long generatedId = 0;
            try (ResultSet keys = stmt.getGeneratedKeys()) {
                if (keys.next()) {
                    generatedId = keys.getLong(1);
                }
            }
            return new CategoryBudget(generatedId, budget.category(), budget.monthlyLimit());
        } catch (SQLIntegrityConstraintViolationException e) {
            throw new DuplicateBudgetException(budget.category());
        } catch (SQLException e) {
            if (e.getErrorCode() == MYSQL_DUPLICATE_KEY) {
                throw new DuplicateBudgetException(budget.category());
            }
            throw e;
        }
    }

    public boolean update(long userId, long id, CategoryBudget budget) throws SQLException {
        String sql = "UPDATE category_budgets SET category = ?, monthly_limit = ? WHERE id = ? AND user_id = ?";
        try (Connection conn = db.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, budget.category());
            stmt.setBigDecimal(2, budget.monthlyLimit());
            stmt.setLong(3, id);
            stmt.setLong(4, userId);
            return stmt.executeUpdate() > 0;
        } catch (SQLIntegrityConstraintViolationException e) {
            throw new DuplicateBudgetException(budget.category());
        } catch (SQLException e) {
            if (e.getErrorCode() == MYSQL_DUPLICATE_KEY) {
                throw new DuplicateBudgetException(budget.category());
            }
            throw e;
        }
    }

    public boolean delete(long userId, long id) throws SQLException {
        String sql = "DELETE FROM category_budgets WHERE id = ? AND user_id = ?";
        try (Connection conn = db.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setLong(1, id);
            stmt.setLong(2, userId);
            return stmt.executeUpdate() > 0;
        }
    }

    /**
     * Calculates current-month (or specified yyyy-MM month) expense totals per budgeted category
     * for the given user only, returning structured alert/status details.
     */
    public Map<String, Object> getSpendingAlerts(long userId, String monthParam) throws SQLException {
        YearMonth month = parseMonth(monthParam);
        Date startDate = Date.valueOf(month.atDay(1));
        Date nextMonthStart = Date.valueOf(month.plusMonths(1).atDay(1));

        String sql =
                "SELECT b.id, b.category, b.monthly_limit, COALESCE(SUM(t.amount), 0) AS spent " +
                "FROM category_budgets b " +
                "LEFT JOIN transactions t " +
                "    ON t.category = b.category " +
                "    AND t.user_id = b.user_id " +
                "    AND t.type = 'EXPENSE' " +
                "    AND t.tx_date >= ? " +
                "    AND t.tx_date < ? " +
                "WHERE b.user_id = ? " +
                "GROUP BY b.id, b.category, b.monthly_limit " +
                "ORDER BY (COALESCE(SUM(t.amount), 0) / b.monthly_limit) DESC, b.category ASC";

        List<SpendingAlert> items = new ArrayList<>();
        int warningCount = 0;
        int exceededCount = 0;

        try (Connection conn = db.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setDate(1, startDate);
            stmt.setDate(2, nextMonthStart);
            stmt.setLong(3, userId);

            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    long id = rs.getLong("id");
                    String category = rs.getString("category");
                    BigDecimal limit = rs.getBigDecimal("monthly_limit");
                    BigDecimal spent = rs.getBigDecimal("spent");

                    SpendingAlert alert = SpendingAlert.calculate(id, category, limit, spent);
                    if (SpendingAlert.STATUS_EXCEEDED.equals(alert.status())) {
                        exceededCount++;
                    } else if (SpendingAlert.STATUS_WARNING.equals(alert.status())) {
                        warningCount++;
                    }
                    items.add(alert);
                }
            }
        }

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("month", month.toString());
        response.put("alertCount", warningCount + exceededCount);
        response.put("warningCount", warningCount);
        response.put("exceededCount", exceededCount);
        response.put("items", items);
        return response;
    }

    private YearMonth parseMonth(String monthParam) {
        if (monthParam == null || monthParam.isBlank()) {
            return YearMonth.now();
        }
        try {
            return YearMonth.parse(monthParam.trim());
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid month format. Use yyyy-MM.");
        }
    }

    public static class DuplicateBudgetException extends RuntimeException {
        public DuplicateBudgetException(String category) {
            super("A budget for " + category + " already exists. Edit it instead.");
        }
    }
}
