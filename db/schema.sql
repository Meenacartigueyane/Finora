CREATE DATABASE IF NOT EXISTS finora CHARACTER SET utf8mb4;

USE finora;

show tables;

show tables from finora;

CREATE TABLE IF NOT EXISTS transactions (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    type ENUM('INCOME', 'EXPENSE') NOT NULL,
    amount DECIMAL(12, 2) NOT NULL CHECK (amount > 0),
    category VARCHAR(30) NOT NULL,
    tx_date DATE NOT NULL,
    note VARCHAR(200) NOT NULL DEFAULT '',
    INDEX idx_date (tx_date)
);

use finora;

describe transactions;

select * from transactions;