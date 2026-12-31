package com.finora;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Calculated monthly spending status comparing actual category expenses against a budget.
 */
public record SpendingAlert(
        long id,
        String category,
        BigDecimal monthlyLimit,
        BigDecimal spent,
        BigDecimal remaining,
        BigDecimal percentUsed,
        String status,
        String message
) {
    public static final String STATUS_SAFE = "SAFE";
    public static final String STATUS_WARNING = "WARNING";
    public static final String STATUS_EXCEEDED = "EXCEEDED";

    private static final BigDecimal EIGHTY = new BigDecimal("80");
    private static final BigDecimal HUNDRED = new BigDecimal("100");

    public static SpendingAlert calculate(long id, String category, BigDecimal monthlyLimit, BigDecimal spent) {
        BigDecimal safeSpent = spent == null ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP) : spent.setScale(2, RoundingMode.HALF_UP);
        BigDecimal safeLimit = monthlyLimit.setScale(2, RoundingMode.HALF_UP);
        BigDecimal remaining = safeLimit.subtract(safeSpent);
        BigDecimal percentUsed = safeSpent.multiply(HUNDRED).divide(safeLimit, 1, RoundingMode.HALF_UP);

        String status;
        String message;
        if (safeSpent.compareTo(safeLimit) > 0) {
            status = STATUS_EXCEEDED;
            BigDecimal overBy = safeSpent.subtract(safeLimit);
            message = "Budget exceeded for " + category + " (" + percentUsed.stripTrailingZeros().toPlainString()
                    + "% used, over by ₹" + overBy.toPlainString() + ").";
        } else if (safeSpent.multiply(HUNDRED).compareTo(safeLimit.multiply(EIGHTY)) >= 0) {
            status = STATUS_WARNING;
            message = "Alert: " + category + " has reached " + percentUsed.stripTrailingZeros().toPlainString()
                    + "% of the monthly budget.";
        } else {
            status = STATUS_SAFE;
            message = "Within budget (" + percentUsed.stripTrailingZeros().toPlainString() + "% used).";
        }

        return new SpendingAlert(id, category, safeLimit, safeSpent, remaining, percentUsed, status, message);
    }
}
