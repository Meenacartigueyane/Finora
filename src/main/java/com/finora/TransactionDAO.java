package com.finora;

import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Data Access Object (DAO) for CRUD and summary queries on the transactions table.
 */
public class TransactionDAO {
    private final DatabaseConnection db;

    public TransactionDAO(DatabaseConnection db) {
        this.db = db;
    }

    public List<Transaction> findAll(long userId, String type, String category, String from, String to) throws SQLException {
        StringBuilder sql = new StringBuilder(
                "SELECT id, type, amount, category, CAST(tx_date AS CHAR) AS date, note " +
                "FROM transactions WHERE user_id = ?"
        );
        List<Object> params = new ArrayList<>();
        params.add(userId);

        if (type != null && !type.isBlank()) {
            sql.append(" AND type = ?");
            params.add(type.trim());
        }
        if (category != null && !category.isBlank()) {
            sql.append(" AND category = ?");
            params.add(category.trim());
        }
        if (from != null && !from.isBlank()) {
            sql.append(" AND tx_date >= ?");
            params.add(parseDateParam(from.trim(), "from"));
        }
        if (to != null && !to.isBlank()) {
            sql.append(" AND tx_date <= ?");
            params.add(parseDateParam(to.trim(), "to"));
        }
        sql.append(" ORDER BY tx_date DESC, id DESC");

        try (Connection conn = db.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql.toString())) {
            bindParameters(stmt, params);
            try (ResultSet rs = stmt.executeQuery()) {
                List<Transaction> results = new ArrayList<>();
                while (rs.next()) {
                    results.add(mapRow(rs));
                }
                return results;
            }
        }
    }

    public Transaction create(long userId, Transaction t) throws SQLException {
        String sql = "INSERT INTO transactions (user_id, type, amount, category, tx_date, note) VALUES (?, ?, ?, ?, ?, ?)";
        try (Connection conn = db.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            stmt.setLong(1, userId);
            stmt.setString(2, t.type());
            stmt.setBigDecimal(3, t.amount());
            stmt.setString(4, t.category());
            stmt.setDate(5, Date.valueOf(LocalDate.parse(t.date())));
            stmt.setString(6, t.normalizedNote());
            stmt.executeUpdate();

            long generatedId = 0;
            try (ResultSet keys = stmt.getGeneratedKeys()) {
                if (keys.next()) {
                    generatedId = keys.getLong(1);
                }
            }
            return new Transaction(generatedId, t.type(), t.amount(), t.category(), t.date(), t.normalizedNote());
        }
    }

    public boolean update(long userId, long id, Transaction t) throws SQLException {
        String sql = "UPDATE transactions SET type = ?, amount = ?, category = ?, tx_date = ?, note = ? " +
                "WHERE id = ? AND user_id = ?";
        try (Connection conn = db.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, t.type());
            stmt.setBigDecimal(2, t.amount());
            stmt.setString(3, t.category());
            stmt.setDate(4, Date.valueOf(LocalDate.parse(t.date())));
            stmt.setString(5, t.normalizedNote());
            stmt.setLong(6, id);
            stmt.setLong(7, userId);
            return stmt.executeUpdate() > 0;
        }
    }

    public boolean delete(long userId, long id) throws SQLException {
        String sql = "DELETE FROM transactions WHERE id = ? AND user_id = ?";
        try (Connection conn = db.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setLong(1, id);
            stmt.setLong(2, userId);
            return stmt.executeUpdate() > 0;
        }
    }

    /**
     * Totals are all-time for the user; current covers currentMonth (yyyy-MM);
     * categories cover the given month (yyyy-MM), or all time if blank.
     */
    public Map<String, Object> summary(long userId, String month, String currentMonth) throws SQLException {
        String normalizedMonth = month == null ? "" : month.trim();
        if (!normalizedMonth.isEmpty()) {
            try {
                YearMonth.parse(normalizedMonth);
            } catch (Exception e) {
                throw new IllegalArgumentException("Invalid month format. Use yyyy-MM.");
            }
        }

        String inc = "COALESCE(SUM(CASE WHEN type = 'INCOME' THEN amount END), 0) AS income, ";
        String exp = "COALESCE(SUM(CASE WHEN type = 'EXPENSE' THEN amount END), 0) AS expense";

        try (Connection conn = db.getConnection()) {
            Map<String, Object> totals = queryRows(
                    conn,
                    "SELECT " + inc + exp + " FROM transactions WHERE user_id = ?",
                    userId
            ).get(0);

            Map<String, Object> current = queryRows(
                    conn,
                    "SELECT " + inc + exp + " FROM transactions WHERE user_id = ? AND SUBSTR(CAST(tx_date AS CHAR), 1, 7) = ?",
                    userId,
                    currentMonth
            ).get(0);

            List<Map<String, Object>> monthly = queryRows(
                    conn,
                    "SELECT SUBSTR(CAST(tx_date AS CHAR), 1, 7) AS month, " + inc + exp +
                    " FROM transactions WHERE user_id = ? GROUP BY month ORDER BY month DESC LIMIT 12",
                    userId
            );
            Collections.reverse(monthly);

            List<Map<String, Object>> categories = queryRows(
                    conn,
                    "SELECT category, SUM(amount) AS total, COUNT(*) AS count FROM transactions " +
                    "WHERE user_id = ? AND type = 'EXPENSE' AND (? = '' OR SUBSTR(CAST(tx_date AS CHAR), 1, 7) = ?) " +
                    "GROUP BY category ORDER BY total DESC",
                    userId,
                    normalizedMonth,
                    normalizedMonth
            );

            return Map.of(
                    "totals", totals,
                    "current", current,
                    "monthly", monthly,
                    "categories", categories
            );
        }
    }

    private List<Map<String, Object>> queryRows(Connection conn, String sql, Object... args) throws SQLException {
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            for (int i = 0; i < args.length; i++) {
                stmt.setObject(i + 1, args[i]);
            }
            try (ResultSet rs = stmt.executeQuery()) {
                List<Map<String, Object>> rows = new ArrayList<>();
                ResultSetMetaData meta = rs.getMetaData();
                int columnCount = meta.getColumnCount();
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    for (int i = 1; i <= columnCount; i++) {
                        row.put(meta.getColumnLabel(i), rs.getObject(i));
                    }
                    rows.add(row);
                }
                return rows;
            }
        }
    }

    private Transaction mapRow(ResultSet rs) throws SQLException {
        return new Transaction(
                rs.getLong("id"),
                rs.getString("type"),
                rs.getBigDecimal("amount"),
                rs.getString("category"),
                rs.getString("date"),
                rs.getString("note")
        );
    }

    private Date parseDateParam(String value, String name) {
        try {
            return Date.valueOf(LocalDate.parse(value));
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid '" + name + "' date. Use yyyy-MM-dd.");
        }
    }

    private void bindParameters(PreparedStatement stmt, List<Object> params) throws SQLException {
        for (int i = 0; i < params.size(); i++) {
            stmt.setObject(i + 1, params.get(i));
        }
    }
}
