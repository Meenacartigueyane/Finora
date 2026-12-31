-- Additional table for Smart Spending Alerts.
-- Does not drop, modify, or recreate the existing transactions table.

USE finora;

CREATE TABLE IF NOT EXISTS category_budgets (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    category VARCHAR(30) NOT NULL UNIQUE,
    monthly_limit DECIMAL(12, 2) NOT NULL CHECK (monthly_limit > 0),
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
);
