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
    │   ├── AdminDAO.java              # Admin stats, user management & read-only monitoring
    │   ├── AdminAuthService.java      # ADMIN_PASSWORD bootstrap & BCrypt admin sessions
    │   ├── AdminController.java       # Admin login/logout, page guard & /api/admin/* routes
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
        ├── admin-login.html
        ├── admin-dashboard.html
        ├── admin.js
        ├── admin.css
        ├── index.html
        ├── styles.css
        └── app.js
```

## Local Setup & Run (System-Wide Windows)
1. Ensure **JDK 17 LTS**, **Maven 3.10.3**, and the **MySQL 8.0 Windows service** (`MySQL80`, Automatic startup) are available to all Windows accounts.
2. Build the runnable JAR once (as the project owner / admin):
   ```powershell
   cd D:\finora\finora
   mvn clean package -DskipTests
   ```
   *(All other Windows users only need Read & Execute access to `D:\finora\finora` and can run the prebuilt JAR without modifying the project folder.)*
3. Start Finora from any Windows user account using the launcher script (prompts securely for the DB password if `DB_PASSWORD` is not already set — never hardcoded):
   ```powershell
   powershell -ExecutionPolicy Bypass -File D:\finora\finora\scripts\start-finora.ps1
   ```
   *(Use `-CheckDb` to verify MySQL connectivity without starting the server.)*
4. Or open `D:\finora\finora` in **VS Code** or **Antigravity** and run the **Finora: Run Server** launch configuration / task in `.vscode/`.
5. Open http://127.0.0.1:7070

### Environment Variables (Never Hardcode Passwords)
- `DB_URL` — default `jdbc:mysql://localhost:3306/finora`
- `DB_USER` — default `root` (recommended: use a dedicated `finora_app` MySQL user with privileges only on `finora`)
- `DB_PASSWORD` — supply via User environment variable or secure interactive prompt
- `HOST` — default `127.0.0.1` (local-only)
- `PORT` — default `7070`
- `COOKIE_SECURE` — default `false` for local HTTP (`true` only behind HTTPS)
- `ADMIN_PASSWORD` — password for the separate `admin@finora.com` Admin Portal (BCrypt-hashed in MySQL, never hardcoded; 8–72 characters)

### Running with Admin Portal (PowerShell)
```powershell
cd D:\finora\finora
$env:DB_USER="root"
$env:DB_PASSWORD="your_mysql_password"
$env:ADMIN_PASSWORD="your_strong_admin_password"
mvn compile exec:java
```
Open:
- User App: http://127.0.0.1:7070
- Admin Portal: http://127.0.0.1:7070/admin-login.html

On startup, Finora verifies MySQL connectivity (`SELECT 1`), then safely runs idempotent `CREATE TABLE IF NOT EXISTS` and column/index migrations without deleting existing data.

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
| POST | `/api/admin/auth/login` | Admin login (`admin@finora.com`, separate `FINORA_ADMIN_SESSION` cookie) |
| POST | `/api/admin/auth/logout` | Admin logout and clear admin session |
| GET | `/api/admin/auth/me` | Verify current admin session |
| GET | `/api/admin/stats` | Platform-wide user, transaction, income & expense statistics (admin only) |
| GET | `/api/admin/users?search=` | List and search registered users (admin only) |
| GET | `/api/admin/users/{id}` | Full read-only financial overview for a user (admin only) |
| GET | `/api/admin/users/{id}/transactions` | Read-only transaction history for a user (admin only) |
| GET | `/api/admin/users/{id}/budgets` | Read-only category budgets & alerts for a user (admin only) |
| PUT | `/api/admin/users/{id}/status` | Activate or deactivate a user account without deleting records (admin only) |

## Downloadable PDF Financial Report
- Click **Download PDF Report** in the Reports section, choose a month and year, and download a formatted A4 PDF report generated with OpenPDF (`2.0.3`, Java 17 compatible).
- Includes Finora branding, report generation date, monthly summary (income, expenses, balance/savings), Smart Spending Alerts, category-wise expense breakdown, monthly category budget status, and complete transaction history.

## Smart Spending Alerts
- Budgets are stored in the additional `category_budgets` table (defined in `db/category_budgets.sql`, and automatically ensured on server startup with `CREATE TABLE IF NOT EXISTS` without touching `transactions`).
- Reaching **80%** of a category's monthly budget triggers a `WARNING` alert; exceeding **100%** triggers an `EXCEEDED` warning.
- Alerts appear on the Dashboard (and Expenses view) and refresh automatically whenever any transaction or budget is added, edited, or deleted.

## Notes
- All user data endpoints require a valid server-side session (`FINORA_SESSION` `HttpOnly; SameSite=Lax` cookie). User IDs are always read from the authenticated session, never from request parameters or bodies.
- For multi-user Windows setups, keep `D:\finora\finora` writable only by the owner and Administrators, with Read & Execute for other local users. Standard users can run the prebuilt `target/finora-1.0.0.jar` via `scripts/start-finora.ps1`.
