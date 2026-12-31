-- Additional table for Smart Spending Alerts (multi-user scoped).
-- Safe and idempotent: does not drop, modify, or recreate existing tables.
-- Run against your selected database (e.g. finora locally or railway on Railway).

CREATE TABLE IF NOT EXISTS category_budgets (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    category VARCHAR(30) NOT NULL,
    monthly_limit DECIMAL(12, 2) NOT NULL CHECK (monthly_limit > 0),
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uq_budgets_user_category (user_id, category),
    CONSTRAINT fk_budgets_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) CHARACTER SET utf8mb4;
