package com.finora;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Aggregated financial data for a single month's PDF report.
 */
public record MonthlyReport(
        YearMonth month,
        LocalDateTime generatedAt,
        BigDecimal totalIncome,
        BigDecimal totalExpenses,
        BigDecimal balance,
        List<CategoryBreakdown> categoryBreakdown,
        List<Transaction> transactions,
        List<SpendingAlert> budgetStatuses,
        List<SpendingAlert> activeAlerts
) {
    public record CategoryBreakdown(
            String category,
            int count,
            BigDecimal total,
            BigDecimal percentShare
    ) {}

    private static final BigDecimal HUNDRED = new BigDecimal("100");

    public static MonthlyReport fromData(
            YearMonth month,
            LocalDateTime generatedAt,
            List<Transaction> rawTransactions,
            List<SpendingAlert> budgetStatuses
    ) {
        List<Transaction> sortedTx = new ArrayList<>(rawTransactions);
        sortedTx.sort(Comparator.comparing(Transaction::date).thenComparingLong(Transaction::id));

        BigDecimal totalIncome = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        BigDecimal totalExpenses = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

        Map<String, BigDecimal> expenseTotals = new LinkedHashMap<>();
        Map<String, Integer> expenseCounts = new LinkedHashMap<>();

        for (Transaction tx : sortedTx) {
            BigDecimal amt = tx.amount() == null ? BigDecimal.ZERO : tx.amount();
            if ("INCOME".equals(tx.type())) {
                totalIncome = totalIncome.add(amt);
            } else if ("EXPENSE".equals(tx.type())) {
                totalExpenses = totalExpenses.add(amt);
                expenseTotals.merge(tx.category(), amt, BigDecimal::add);
                expenseCounts.merge(tx.category(), 1, Integer::sum);
            }
        }

        totalIncome = totalIncome.setScale(2, RoundingMode.HALF_UP);
        totalExpenses = totalExpenses.setScale(2, RoundingMode.HALF_UP);
        BigDecimal balance = totalIncome.subtract(totalExpenses).setScale(2, RoundingMode.HALF_UP);

        List<CategoryBreakdown> breakdown = new ArrayList<>();
        for (Map.Entry<String, BigDecimal> entry : expenseTotals.entrySet()) {
            String cat = entry.getKey();
            BigDecimal catTotal = entry.getValue().setScale(2, RoundingMode.HALF_UP);
            int count = expenseCounts.getOrDefault(cat, 0);
            BigDecimal share = totalExpenses.compareTo(BigDecimal.ZERO) > 0
                    ? catTotal.multiply(HUNDRED).divide(totalExpenses, 1, RoundingMode.HALF_UP)
                    : BigDecimal.ZERO.setScale(1, RoundingMode.HALF_UP);
            breakdown.add(new CategoryBreakdown(cat, count, catTotal, share));
        }
        breakdown.sort(Comparator.comparing(CategoryBreakdown::total).reversed()
                .thenComparing(CategoryBreakdown::category));

        List<SpendingAlert> activeAlerts = budgetStatuses.stream()
                .filter(a -> SpendingAlert.STATUS_EXCEEDED.equals(a.status())
                        || SpendingAlert.STATUS_WARNING.equals(a.status()))
                .toList();

        return new MonthlyReport(
                month,
                generatedAt,
                totalIncome,
                totalExpenses,
                balance,
                breakdown,
                sortedTx,
                budgetStatuses,
                activeAlerts
        );
    }
}
