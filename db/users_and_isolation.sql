-- Multi-user authentication and data isolation migration for Finora.
-- Preserves existing rows in transactions and category_budgets (does not drop/recreate them).
-- Run against your selected database (e.g. finora locally or railway on Railway).
-- Note: UserDAO.ensureSchema() also applies these changes idempotently on server startup.

CREATE TABLE IF NOT EXISTS users (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    name VARCHAR(100) NOT NULL,
    email VARCHAR(255) NOT NULL UNIQUE,
    password_hash VARCHAR(100) NOT NULL,
    role VARCHAR(20) NOT NULL DEFAULT 'USER',
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
) CHARACTER SET utf8mb4;

CREATE TABLE IF NOT EXISTS user_sessions (
    token_hash CHAR(64) PRIMARY KEY,
    user_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expires_at DATETIME NOT NULL,
    INDEX idx_sessions_user (user_id),
    INDEX idx_sessions_expires (expires_at),
    CONSTRAINT fk_sessions_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) CHARACTER SET utf8mb4;

-- If transactions already exists without user_id, add it safely (nullable so legacy rows are preserved):
-- ALTER TABLE transactions ADD COLUMN user_id BIGINT NULL;
-- ALTER TABLE transactions ADD INDEX idx_transactions_user_date (user_id, tx_date);
-- ALTER TABLE transactions ADD CONSTRAINT fk_transactions_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE;

-- If category_budgets already exists without user_id, add it and scope uniqueness per (user_id, category):
-- ALTER TABLE category_budgets ADD COLUMN user_id BIGINT NULL;
-- ALTER TABLE category_budgets DROP INDEX category;
-- ALTER TABLE category_budgets ADD UNIQUE KEY uq_budgets_user_category (user_id, category);
-- ALTER TABLE category_budgets ADD CONSTRAINT fk_budgets_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE;

-- If users already exists without role / is_active, add them safely (existing users become active USER accounts):
-- ALTER TABLE users ADD COLUMN role VARCHAR(20) NOT NULL DEFAULT 'USER';
-- ALTER TABLE users ADD COLUMN is_active BOOLEAN NOT NULL DEFAULT TRUE;
