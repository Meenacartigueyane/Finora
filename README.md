# Finora – Smart Personal Finance Tracker
Java 17+, Maven, Javalin 6, JDBC, MySQL Connector/J, Chart.js.

## Project Structure
```text
finora/
├── pom.xml
├── db/
│   ├── schema.sql
│   ├── category_budgets.sql           # Additional table for Smart Spending Alerts
│   └── users_and_isolation.sql        # Multi-user tables & migration reference
└── src/main/
    ├── java/com/finora/
    │   ├── Main.java                  # Entry point, DB migration, Javalin server
    │   ├── DatabaseConnection.java    # JDBC connection helper & health check
    │   ├── User.java                  # Safe public user record (no password hash)
    │   ├── UserDAO.java               # Users, sessions & idempotent schema migration
    │   ├── AuthController.java        # Register, login, logout, BCrypt & session guard
    │   ├── Transaction.java           # Transaction model & validation
    │   ├── TransactionController.java # User-scoped Transaction REST API
    │   ├── TransactionDAO.java        # User-scoped Transaction JDBC CRUD & summaries
    │   ├── CategoryBudget.java        # Category budget model & validation
    │   ├── SpendingAlert.java         # 80% / 100% spending alert calculation
    │   ├── BudgetController.java      # User-scoped Budgets & Alerts API
    │   ├── BudgetDAO.java             # User-scoped category_budgets JDBC CRUD & alerts
    │   ├── MonthlyReport.java         # Monthly report aggregation model
    │   ├── ReportPdfGenerator.java    # OpenPDF monthly report renderer
    │   └── ReportController.java      # User-scoped Downloadable PDF report endpoint
    └── resources/public/
        ├── login.html
        ├── register.html
        ├── auth.js
        ├── index.html
        ├── styles.css
        └── app.js
```

## Setup & Run (Existing Database)
Assumes the `finora` database and `transactions` table are already created in MySQL.

1. Ensure JDK 17+, Maven (`mvn`), and MySQL 8 are installed and running.
2. Set your MySQL credentials in PowerShell:
   ```powershell
   cd d:\finora\finora
   $env:DB_USER="root"
   $env:DB_PASSWORD="yourpassword"
   ```
   *(Optional: `$env:DB_URL="jdbc:mysql://localhost:3306/finora"`, `$env:HOST="127.0.0.1"`, `$env:PORT="7070"`)*
3. Verify only the MySQL connection:
   ```powershell
   mvn compile exec:java "-Dexec.args=--check-db"
   ```
4. Run the server:
   ```powershell
   mvn compile exec:java
   ```
5. Verify in your browser or PowerShell:
   - Health check: http://127.0.0.1:7070/api/health
   - App UI: http://127.0.0.1:7070

## API
| Method | Path | Purpose |
|---|---|---|
| GET | `/api/health` | Verify MySQL connection (public) |
| POST | `/api/auth/register` | Create account (BCrypt) and start session |
| POST | `/api/auth/login` | Log in with email/password and start session |
| POST | `/api/auth/logout` | Invalidate session and clear cookie |
| GET | `/api/auth/me` | Return logged-in user (401 if unauthenticated) |
| GET | `/api/categories` | Category lists (authenticated) |
| GET | `/api/transactions?type&category&from&to` | List and filter |
| POST | `/api/transactions` | Add transaction |
| PUT | `/api/transactions/{id}` | Edit transaction |
| DELETE | `/api/transactions/{id}` | Delete transaction |
| GET | `/api/summary?month=yyyy-MM` | Totals, monthly chart data, categories |
| GET | `/api/budgets` | List monthly category budgets |
| POST | `/api/budgets` | Add a category budget |
| PUT | `/api/budgets/{id}` | Edit a category budget |
| DELETE | `/api/budgets/{id}` | Delete a category budget |
| GET | `/api/alerts?month=yyyy-MM` | Current-month (or given month) spending alerts vs budgets |
| GET | `/api/reports/pdf?year=YYYY&month=MM` | Download monthly PDF financial report (also accepts `?month=yyyy-MM`) |

## Downloadable PDF Financial Report
- Click **Download PDF Report** in the Reports section, choose a month and year, and download a formatted A4 PDF report generated with OpenPDF (`2.0.3`, Java 17 compatible).
- Includes Finora branding, report generation date, monthly summary (income, expenses, balance/savings), Smart Spending Alerts, category-wise expense breakdown, monthly category budget status, and complete transaction history.

## Smart Spending Alerts
- Budgets are stored in the additional `category_budgets` table (defined in `db/category_budgets.sql`, and automatically ensured on server startup with `CREATE TABLE IF NOT EXISTS` without touching `transactions`).
- Reaching **80%** of a category's monthly budget triggers a `WARNING` alert; exceeding **100%** triggers an `EXCEEDED` warning.
- Alerts appear on the Dashboard (and Expenses view) and refresh automatically whenever any transaction or budget is added, edited, or deleted.

## Deployment (Railway)
Finora includes `railway.json`, `system.properties` (`java.runtime.version=17`), and `maven-shade-plugin` to build a single executable JAR (`target/finora-1.0.0.jar`).

- **Build command**: `mvn clean package -DskipTests`
- **Start command**: `java -jar target/finora-1.0.0.jar`
- **Health check path**: `/api/health`
- **Required Railway environment variables**:
  - `DB_URL` — JDBC URL pointing to your Railway MySQL service, e.g. `jdbc:mysql://<host>:<port>/<database>?allowPublicKeyRetrieval=true&serverTimezone=UTC`
  - `DB_USER` — MySQL username
  - `DB_PASSWORD` — MySQL password
  - `COOKIE_SECURE=true` — marks session cookies `Secure` over HTTPS
  - `HOST=0.0.0.0` (default) and `PORT` (automatically provided by Railway)
- On startup, Finora checks MySQL connectivity (`SELECT 1`), then safely runs idempotent `CREATE TABLE IF NOT EXISTS` and column/index migrations without deleting existing data.

## Notes
- Optional local settings: `DB_URL`, `PORT`, `HOST`, `COOKIE_SECURE=true` (when served behind HTTPS).
- All user data endpoints require a valid server-side session (`FINORA_SESSION` `HttpOnly; SameSite=Lax` cookie). User IDs are always read from the authenticated session, never from request parameters or bodies.
