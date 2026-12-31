package com.finora;

import io.javalin.Javalin;
import io.javalin.http.Context;

import java.sql.SQLException;
import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;

/**
 * Registers the downloadable monthly PDF financial report endpoint.
 */
public class ReportController {
    private final TransactionDAO transactionDAO;
    private final BudgetDAO budgetDAO;
    private final ReportPdfGenerator pdfGenerator;

    public ReportController(TransactionDAO transactionDAO, BudgetDAO budgetDAO, ReportPdfGenerator pdfGenerator) {
        this.transactionDAO = transactionDAO;
        this.budgetDAO = budgetDAO;
        this.pdfGenerator = pdfGenerator;
    }

    public void registerRoutes(Javalin app) {
        app.get("/api/reports/pdf", this::downloadPdf);
    }

    @SuppressWarnings("unchecked")
    private void downloadPdf(Context ctx) throws SQLException {
        long userId = AuthController.currentUserId(ctx);
        YearMonth period = resolvePeriod(ctx.queryParam("year"), ctx.queryParam("month"));
        String startDate = period.atDay(1).toString();
        String endDate = period.atEndOfMonth().toString();

        List<Transaction> transactions = transactionDAO.findAll(userId, null, null, startDate, endDate);
        Map<String, Object> alertData = budgetDAO.getSpendingAlerts(userId, period.toString());
        List<SpendingAlert> budgetStatuses = (List<SpendingAlert>) alertData.getOrDefault("items", List.of());

        MonthlyReport report = MonthlyReport.fromData(period, LocalDateTime.now(), transactions, budgetStatuses);
        byte[] pdfBytes = pdfGenerator.generate(report);

        String fileName = "finora-report-" + period + ".pdf";
        ctx.header("Content-Disposition", "attachment; filename=\"" + fileName + "\"");
        ctx.header("Cache-Control", "no-store");
        ctx.contentType("application/pdf");
        ctx.result(pdfBytes);
    }

    private YearMonth resolvePeriod(String yearParam, String monthParam) {
        boolean hasYear = yearParam != null && !yearParam.isBlank();
        boolean hasMonth = monthParam != null && !monthParam.isBlank();

        if (!hasYear && !hasMonth) {
            return YearMonth.now();
        }
        if (hasMonth && !hasYear) {
            try {
                return YearMonth.parse(monthParam.trim());
            } catch (Exception e) {
                throw new IllegalArgumentException("Invalid month format. Use yyyy-MM (for example, 2026-12).");
            }
        }
        if (hasYear && hasMonth) {
            try {
                int year = Integer.parseInt(yearParam.trim());
                int month = Integer.parseInt(monthParam.trim());
                if (year < 2000 || year > 2100) {
                    throw new IllegalArgumentException("Select a valid year between 2000 and 2100.");
                }
                return YearMonth.of(year, month);
            } catch (DateTimeException | IllegalArgumentException e) {
                throw new IllegalArgumentException("Select a valid month (1-12) and year (2000-2100).");
            }
        }
        throw new IllegalArgumentException("Provide both month and year, or month in yyyy-MM format.");
    }
}
