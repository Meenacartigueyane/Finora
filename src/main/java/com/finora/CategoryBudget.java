package com.finora;

import java.math.BigDecimal;
import java.util.List;

/**
 * Domain model representing a monthly spending budget for an expense category.
 */
public record CategoryBudget(
        long id,
        String category,
        BigDecimal monthlyLimit
) {
    private static final BigDecimal MIN_LIMIT = new BigDecimal("0.01");
    private static final BigDecimal MAX_LIMIT = new BigDecimal("9999999999.99");

    public void validate() {
        List<String> expenseCategories = Transaction.CATEGORIES.get("EXPENSE");
        if (category == null || !expenseCategories.contains(category)) {
            throw new IllegalArgumentException("Choose a valid expense category.");
        }
        if (monthlyLimit == null
                || monthlyLimit.compareTo(MIN_LIMIT) < 0
                || monthlyLimit.compareTo(MAX_LIMIT) > 0) {
            throw new IllegalArgumentException("Enter a budget between 0.01 and 9,999,999,999.99.");
        }
    }
}
