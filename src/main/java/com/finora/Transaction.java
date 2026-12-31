package com.finora;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * Domain model representing a row in the transactions table.
 */
public record Transaction(
        long id,
        String type,
        BigDecimal amount,
        String category,
        String date,
        String note
) {
    private static final BigDecimal MIN_AMOUNT = new BigDecimal("0.01");
    private static final BigDecimal MAX_AMOUNT = new BigDecimal("9999999999.99");

    public static final Map<String, List<String>> CATEGORIES = Map.of(
            "INCOME", List.of("Salary", "Freelance", "Business", "Investment", "Gift", "Other"),
            "EXPENSE", List.of("Food", "Shopping", "Education", "Travel", "Entertainment", "Bills", "Health", "Other")
    );

    public void validate() {
        if (type == null || !CATEGORIES.containsKey(type)) {
            throw new IllegalArgumentException("Choose income or expense.");
        }
        if (category == null || !CATEGORIES.get(type).contains(category)) {
            throw new IllegalArgumentException("Choose a valid category.");
        }
        if (amount == null || amount.compareTo(MIN_AMOUNT) < 0 || amount.compareTo(MAX_AMOUNT) > 0) {
            throw new IllegalArgumentException("Enter an amount between 0.01 and 9,999,999,999.99.");
        }
        try {
            LocalDate.parse(date);
        } catch (Exception e) {
            throw new IllegalArgumentException("Enter a valid date (yyyy-MM-dd).");
        }
        if (note != null && note.length() > 200) {
            throw new IllegalArgumentException("Keep the note under 200 characters.");
        }
    }

    public String normalizedNote() {
        return note == null ? "" : note.trim();
    }
}
