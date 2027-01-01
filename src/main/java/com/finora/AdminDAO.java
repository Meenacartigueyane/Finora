package com.finora;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Data Access Object (DAO) for admin authentication, platform-wide statistics,
 * user management, and read-only monitoring of individual user finances.
 * All queries use JDBC PreparedStatements and never return password hashes or session tokens.
 */
public class AdminDAO {
    private final DatabaseConnection db;

    public AdminDAO(DatabaseConnection db) {
        this.db = db;
    }

    public Optional<AdminAccountWithPassword> findAdminByEmail(String normalizedEmail) throws SQLException {
        String sql =
                "SELECT id, name, email, password_hash, role, is_active " +
                "FROM users WHERE email = ?";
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
                return Optional.of(new AdminAccountWithPassword(user, rs.getString("password_hash")));
            }
        }
    }

    public boolean hasAdminAccount(String normalizedEmail) throws SQLException {
        String sql = "SELECT 1 FROM users WHERE email = ? AND role = 'ADMIN' AND is_active = TRUE";
        try (Connection conn = db.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, normalizedEmail);
            try (ResultSet rs = stmt.executeQuery()) {
                return rs.next();
            }
        }
    }

    public User createAdminAccount(String name, String normalizedEmail, String passwordHash) throws SQLException {
        String sql =
                "INSERT INTO users (name, email, password_hash, role, is_active) " +
                "VALUES (?, ?, ?, 'ADMIN', TRUE)";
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
            return new User(id, name, normalizedEmail, User.ROLE_ADMIN, true);
        }
    }

    public void updateAdminCredentials(long adminId, String passwordHash) throws SQLException {
        String updateSql =
                "UPDATE users SET password_hash = ?, is_active = TRUE " +
                "WHERE id = ? AND role = 'ADMIN'";
        String revokeSql = "DELETE FROM user_sessions WHERE user_id = ?";

        try (Connection conn = db.getConnection()) {
            conn.setAutoCommit(false);
            try (PreparedStatement updateStmt = conn.prepareStatement(updateSql);
                 PreparedStatement revokeStmt = conn.prepareStatement(revokeSql)) {
                updateStmt.setString(1, passwordHash);
                updateStmt.setLong(2, adminId);
                updateStmt.executeUpdate();

                revokeStmt.setLong(1, adminId);
                revokeStmt.executeUpdate();
                conn.commit();
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        }
    }

    public String createAdminSession(long adminId, Instant expiresAt) throws SQLException {
        String rawToken = UserDAO.generateToken();
        String tokenHash = UserDAO.sha256Hex(rawToken);
        String sql = "INSERT INTO user_sessions (token_hash, user_id, expires_at) VALUES (?, ?, ?)";
        try (Connection conn = db.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, tokenHash);
            stmt.setLong(2, adminId);
            stmt.setTimestamp(3, Timestamp.from(expiresAt));
            stmt.executeUpdate();
        }
        return rawToken;
    }

    public Optional<User> findAdminBySessionToken(String rawToken) throws SQLException {
        if (rawToken == null || rawToken.isBlank()) {
            return Optional.empty();
        }
        String tokenHash = UserDAO.sha256Hex(rawToken);
        String sql =
                "SELECT u.id, u.name, u.email, u.role, u.is_active " +
                "FROM user_sessions s " +
                "JOIN users u ON u.id = s.user_id " +
                "WHERE s.token_hash = ? AND s.expires_at > ? AND u.role = 'ADMIN' AND u.is_active = TRUE";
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
            stmt.setString(1, UserDAO.sha256Hex(rawToken));
            stmt.executeUpdate();
        }
    }

    public Map<String, Object> getDashboardStats() throws SQLException {
        String usersSql =
                "SELECT " +
                "    COUNT(*) AS total_users, " +
                "    COALESCE(SUM(CASE WHEN is_active = TRUE THEN 1 ELSE 0 END), 0) AS active_users, " +
                "    COALESCE(SUM(CASE WHEN is_active = FALSE THEN 1 ELSE 0 END), 0) AS deactivated_users " +
                "FROM users WHERE role = 'USER'";

        String txSql =
                "SELECT " +
                "    COUNT(t.id) AS total_transactions, " +
                "    COALESCE(SUM(CASE WHEN t.type = 'INCOME' THEN t.amount END), 0) AS total_income, " +
                "    COALESCE(SUM(CASE WHEN t.type = 'EXPENSE' THEN t.amount END), 0) AS total_expenses " +
                "FROM transactions t " +
                "JOIN users u ON u.id = t.user_id " +
                "WHERE u.role = 'USER'";

        try (Connection conn = db.getConnection()) {
            long totalUsers = 0;
            long activeUsers = 0;
            long deactivatedUsers = 0;
            try (PreparedStatement stmt = conn.prepareStatement(usersSql);
                 ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    totalUsers = rs.getLong("total_users");
                    activeUsers = rs.getLong("active_users");
                    deactivatedUsers = rs.getLong("deactivated_users");
                }
            }

            long totalTransactions = 0;
            BigDecimal totalIncome = zeroMoney();
            BigDecimal totalExpenses = zeroMoney();
            try (PreparedStatement stmt = conn.prepareStatement(txSql);
                 ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    totalTransactions = rs.getLong("total_transactions");
                    totalIncome = moneyScale(rs.getBigDecimal("total_income"));
                    totalExpenses = moneyScale(rs.getBigDecimal("total_expenses"));
                }
            }

            Map<String, Object> stats = new LinkedHashMap<>();
            stats.put("totalUsers", totalUsers);
            stats.put("activeUsers", activeUsers);
            stats.put("deactivatedUsers", deactivatedUsers);
            stats.put("totalTransactions", totalTransactions);
            stats.put("totalIncome", totalIncome);
            stats.put("totalExpenses", totalExpenses);
            stats.put("netBalance", totalIncome.subtract(totalExpenses));
            return stats;
        }
    }

    public List<AdminUserSummary> listUsers(String search) throws SQLException {
        String normalizedSearch = search == null ? "" : search.trim();
        boolean hasSearch = !normalizedSearch.isEmpty();

        StringBuilder sql = new StringBuilder(
                "SELECT u.id, u.name, u.email, u.role, u.is_active, " +
                "       DATE_FORMAT(u.created_at, '%Y-%m-%d %H:%i:%s') AS created_at, " +
                "       COUNT(t.id) AS tx_count, " +
                "       COALESCE(SUM(CASE WHEN t.type = 'INCOME' THEN t.amount END), 0) AS total_income, " +
                "       COALESCE(SUM(CASE WHEN t.type = 'EXPENSE' THEN t.amount END), 0) AS total_expenses " +
                "FROM users u " +
                "LEFT JOIN transactions t ON t.user_id = u.id " +
                "WHERE u.role = 'USER' "
        );
        if (hasSearch) {
            sql.append("AND (LOWER(u.name) LIKE ? OR LOWER(u.email) LIKE ?) ");
        }
        sql.append(
                "GROUP BY u.id, u.name, u.email, u.role, u.is_active, u.created_at " +
                "ORDER BY u.created_at DESC, u.id DESC"
        );

        try (Connection conn = db.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql.toString())) {
            if (hasSearch) {
                String pattern = "%" + normalizedSearch.toLowerCase() + "%";
                stmt.setString(1, pattern);
                stmt.setString(2, pattern);
            }
            try (ResultSet rs = stmt.executeQuery()) {
                List<AdminUserSummary> users = new ArrayList<>();
                while (rs.next()) {
                    users.add(new AdminUserSummary(
                            rs.getLong("id"),
                            rs.getString("name"),
                            rs.getString("email"),
                            rs.getString("role"),
                            rs.getBoolean("is_active"),
                            rs.getString("created_at"),
                            rs.getLong("tx_count"),
                            moneyScale(rs.getBigDecimal("total_income")),
                            moneyScale(rs.getBigDecimal("total_expenses"))
                    ));
                }
                return users;
            }
        }
    }

    public Optional<AdminUserSummary> findUserProfile(long userId) throws SQLException {
        String sql =
                "SELECT u.id, u.name, u.email, u.role, u.is_active, " +
                "       DATE_FORMAT(u.created_at, '%Y-%m-%d %H:%i:%s') AS created_at, " +
                "       COUNT(t.id) AS tx_count, " +
                "       COALESCE(SUM(CASE WHEN t.type = 'INCOME' THEN t.amount END), 0) AS total_income, " +
                "       COALESCE(SUM(CASE WHEN t.type = 'EXPENSE' THEN t.amount END), 0) AS total_expenses " +
                "FROM users u " +
                "LEFT JOIN transactions t ON t.user_id = u.id " +
                "WHERE u.id = ? AND u.role = 'USER' " +
                "GROUP BY u.id, u.name, u.email, u.role, u.is_active, u.created_at";

        try (Connection conn = db.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setLong(1, userId);
            try (ResultSet rs = stmt.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                return Optional.of(new AdminUserSummary(
                        rs.getLong("id"),
                        rs.getString("name"),
                        rs.getString("email"),
                        rs.getString("role"),
                        rs.getBoolean("is_active"),
                        rs.getString("created_at"),
                        rs.getLong("tx_count"),
                        moneyScale(rs.getBigDecimal("total_income")),
                        moneyScale(rs.getBigDecimal("total_expenses"))
                ));
            }
        }
    }

    /**
     * Activates or deactivates a normal user account without deleting any financial data.
     * Deactivating immediately revokes the user's active sessions.
     */
    public boolean updateUserStatus(long userId, boolean active) throws SQLException {
        String updateSql = "UPDATE users SET is_active = ? WHERE id = ? AND role = 'USER'";
        String revokeSessionsSql = "DELETE FROM user_sessions WHERE user_id = ?";

        try (Connection conn = db.getConnection()) {
            conn.setAutoCommit(false);
            try {
                int updated;
                try (PreparedStatement stmt = conn.prepareStatement(updateSql)) {
                    stmt.setBoolean(1, active);
                    stmt.setLong(2, userId);
                    updated = stmt.executeUpdate();
                }
                if (updated > 0 && !active) {
                    try (PreparedStatement stmt = conn.prepareStatement(revokeSessionsSql)) {
                        stmt.setLong(1, userId);
                        stmt.executeUpdate();
                    }
                }
                conn.commit();
                return updated > 0;
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        }
    }

    public List<Transaction> getUserTransactions(long userId, String type, String monthParam) throws SQLException {
        StringBuilder sql = new StringBuilder(
                "SELECT t.id, t.type, t.amount, t.category, CAST(t.tx_date AS CHAR) AS date, t.note " +
                "FROM transactions t " +
                "JOIN users u ON u.id = t.user_id " +
                "WHERE t.user_id = ? AND u.role = 'USER'"
        );
        List<Object> params = new ArrayList<>();
        params.add(userId);

        if (type != null && !type.isBlank()) {
            String normalizedType = type.trim().toUpperCase();
            if (!"INCOME".equals(normalizedType) && !"EXPENSE".equals(normalizedType)) {
                throw new IllegalArgumentException("Invalid transaction type. Use INCOME or EXPENSE.");
            }
            sql.append(" AND t.type = ?");
            params.add(normalizedType);
        }
        if (monthParam != null && !monthParam.isBlank()) {
            YearMonth month = parseMonth(monthParam);
            sql.append(" AND t.tx_date >= ? AND t.tx_date < ?");
            params.add(Date.valueOf(month.atDay(1)));
            params.add(Date.valueOf(month.plusMonths(1).atDay(1)));
        }
        sql.append(" ORDER BY t.tx_date DESC, t.id DESC");

        try (Connection conn = db.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql.toString())) {
            for (int i = 0; i < params.size(); i++) {
                stmt.setObject(i + 1, params.get(i));
            }
            try (ResultSet rs = stmt.executeQuery()) {
                List<Transaction> results = new ArrayList<>();
                while (rs.next()) {
                    results.add(new Transaction(
                            rs.getLong("id"),
                            rs.getString("type"),
                            moneyScale(rs.getBigDecimal("amount")),
                            rs.getString("category"),
                            rs.getString("date"),
                            rs.getString("note")
                    ));
                }
                return results;
            }
        }
    }

    public List<SpendingAlert> getUserBudgets(long userId, String monthParam) throws SQLException {
        YearMonth month = (monthParam == null || monthParam.isBlank()) ? YearMonth.now() : parseMonth(monthParam);
        Date startDate = Date.valueOf(month.atDay(1));
        Date nextMonthStart = Date.valueOf(month.plusMonths(1).atDay(1));

        String sql =
                "SELECT b.id, b.category, b.monthly_limit, COALESCE(SUM(t.amount), 0) AS spent " +
                "FROM category_budgets b " +
                "JOIN users u ON u.id = b.user_id " +
                "LEFT JOIN transactions t " +
                "    ON t.category = b.category " +
                "    AND t.user_id = b.user_id " +
                "    AND t.type = 'EXPENSE' " +
                "    AND t.tx_date >= ? " +
                "    AND t.tx_date < ? " +
                "WHERE b.user_id = ? AND u.role = 'USER' " +
                "GROUP BY b.id, b.category, b.monthly_limit " +
                "ORDER BY (COALESCE(SUM(t.amount), 0) / b.monthly_limit) DESC, b.category ASC";

        try (Connection conn = db.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setDate(1, startDate);
            stmt.setDate(2, nextMonthStart);
            stmt.setLong(3, userId);

            try (ResultSet rs = stmt.executeQuery()) {
                List<SpendingAlert> items = new ArrayList<>();
                while (rs.next()) {
                    items.add(SpendingAlert.calculate(
                            rs.getLong("id"),
                            rs.getString("category"),
                            rs.getBigDecimal("monthly_limit"),
                            rs.getBigDecimal("spent")
                    ));
                }
                return items;
            }
        }
    }

    public List<Map<String, Object>> getUserMonthlySummary(long userId) throws SQLException {
        String sql =
                "SELECT SUBSTR(CAST(t.tx_date AS CHAR), 1, 7) AS month, " +
                "       COALESCE(SUM(CASE WHEN t.type = 'INCOME' THEN t.amount END), 0) AS income, " +
                "       COALESCE(SUM(CASE WHEN t.type = 'EXPENSE' THEN t.amount END), 0) AS expense " +
                "FROM transactions t " +
                "JOIN users u ON u.id = t.user_id " +
                "WHERE t.user_id = ? AND u.role = 'USER' " +
                "GROUP BY month " +
                "ORDER BY month DESC " +
                "LIMIT 12";

        try (Connection conn = db.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setLong(1, userId);
            try (ResultSet rs = stmt.executeQuery()) {
                List<Map<String, Object>> rows = new ArrayList<>();
                while (rs.next()) {
                    BigDecimal income = moneyScale(rs.getBigDecimal("income"));
                    BigDecimal expense = moneyScale(rs.getBigDecimal("expense"));
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("month", rs.getString("month"));
                    row.put("income", income);
                    row.put("expense", expense);
                    row.put("balance", income.subtract(expense));
                    rows.add(row);
                }
                Collections.reverse(rows);
                return rows;
            }
        }
    }

    public Optional<Map<String, Object>> getUserDetail(long userId, String monthParam) throws SQLException {
        Optional<AdminUserSummary> profileOpt = findUserProfile(userId);
        if (profileOpt.isEmpty()) {
            return Optional.empty();
        }
        AdminUserSummary profile = profileOpt.get();
        YearMonth budgetMonth = (monthParam == null || monthParam.isBlank()) ? YearMonth.now() : parseMonth(monthParam);

        List<Transaction> allTransactions = getUserTransactions(userId, null, null);
        List<Transaction> incomeTransactions = allTransactions.stream()
                .filter(t -> "INCOME".equals(t.type()))
                .toList();
        List<Transaction> expenseTransactions = allTransactions.stream()
                .filter(t -> "EXPENSE".equals(t.type()))
                .toList();
        List<SpendingAlert> budgets = getUserBudgets(userId, budgetMonth.toString());
        List<Map<String, Object>> monthlySummary = getUserMonthlySummary(userId);

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("totalIncome", profile.totalIncome());
        summary.put("totalExpenses", profile.totalExpenses());
        summary.put("balance", profile.totalIncome().subtract(profile.totalExpenses()));
        summary.put("transactionCount", allTransactions.size());
        summary.put("incomeCount", incomeTransactions.size());
        summary.put("expenseCount", expenseTransactions.size());

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("user", profile);
        detail.put("budgetMonth", budgetMonth.toString());
        detail.put("summary", summary);
        detail.put("monthlySummary", monthlySummary);
        detail.put("incomeTransactions", incomeTransactions);
        detail.put("expenseTransactions", expenseTransactions);
        detail.put("transactions", allTransactions);
        detail.put("budgets", budgets);
        return Optional.of(detail);
    }

    private YearMonth parseMonth(String monthParam) {
        try {
            return YearMonth.parse(monthParam.trim());
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid month format. Use yyyy-MM.");
        }
    }

    private static BigDecimal zeroMoney() {
        return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
    }

    private static BigDecimal moneyScale(BigDecimal value) {
        return value == null ? zeroMoney() : value.setScale(2, RoundingMode.HALF_UP);
    }

    public record AdminAccountWithPassword(User user, String passwordHash) {}

    public record AdminUserSummary(
            long id,
            String name,
            String email,
            String role,
            boolean active,
            String createdAt,
            long transactionCount,
            BigDecimal totalIncome,
            BigDecimal totalExpenses
    ) {}
}
