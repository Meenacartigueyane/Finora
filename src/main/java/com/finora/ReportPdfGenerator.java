package com.finora;

import com.lowagie.text.Document;
import com.lowagie.text.DocumentException;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.Rectangle;
import com.lowagie.text.pdf.ColumnText;
import com.lowagie.text.pdf.PdfContentByte;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfPageEventHelper;
import com.lowagie.text.pdf.PdfWriter;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.NumberFormat;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/**
 * Generates a formatted monthly financial report PDF using OpenPDF.
 */
public class ReportPdfGenerator {
    private static final Color BRAND_VIOLET = new Color(118, 88, 214);
    private static final Color INK_DARK = new Color(45, 35, 80);
    private static final Color MUTED = new Color(117, 109, 147);
    private static final Color LAVENDER_BG = new Color(243, 239, 253);
    private static final Color STRIPE_BG = new Color(250, 248, 255);
    private static final Color BORDER_LIGHT = new Color(224, 216, 245);

    private static final Color GREEN = new Color(31, 138, 104);
    private static final Color GREEN_BG = new Color(230, 246, 240);
    private static final Color RED = new Color(194, 69, 107);
    private static final Color RED_BG = new Color(253, 232, 238);
    private static final Color AMBER = new Color(180, 83, 9);
    private static final Color AMBER_BG = new Color(254, 243, 199);

    private static final DateTimeFormatter MONTH_LABEL = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter GENERATED_FMT = DateTimeFormatter.ofPattern("dd MMM yyyy, hh:mm a", Locale.ENGLISH);

    private static final Font BRAND_FONT = new Font(Font.HELVETICA, 22, Font.BOLD, Color.WHITE);
    private static final Font HEADER_SUB_FONT = new Font(Font.HELVETICA, 11, Font.NORMAL, new Color(233, 226, 251));
    private static final Font HEADER_META_FONT = new Font(Font.HELVETICA, 9, Font.NORMAL, Color.WHITE);
    private static final Font SECTION_FONT = new Font(Font.HELVETICA, 12, Font.BOLD, INK_DARK);
    private static final Font TH_FONT = new Font(Font.HELVETICA, 8.5f, Font.BOLD, INK_DARK);
    private static final Font CELL_FONT = new Font(Font.HELVETICA, 8.5f, Font.NORMAL, INK_DARK);
    private static final Font CELL_BOLD = new Font(Font.HELVETICA, 8.5f, Font.BOLD, INK_DARK);
    private static final Font MUTED_FONT = new Font(Font.HELVETICA, 8.5f, Font.ITALIC, MUTED);
    private static final Font KPI_LABEL_FONT = new Font(Font.HELVETICA, 8.5f, Font.BOLD, MUTED);
    private static final Font KPI_VALUE_INCOME = new Font(Font.HELVETICA, 13.5f, Font.BOLD, GREEN);
    private static final Font KPI_VALUE_EXPENSE = new Font(Font.HELVETICA, 13.5f, Font.BOLD, RED);
    private static final Font KPI_VALUE_BALANCE = new Font(Font.HELVETICA, 13.5f, Font.BOLD, BRAND_VIOLET);
    private static final Font KPI_NOTE_FONT = new Font(Font.HELVETICA, 7.5f, Font.NORMAL, MUTED);
    private static final Font FOOTER_FONT = new Font(Font.HELVETICA, 8, Font.NORMAL, MUTED);

    public byte[] generate(MonthlyReport report) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document document = new Document(PageSize.A4, 34, 34, 30, 44);

        try {
            PdfWriter writer = PdfWriter.getInstance(document, out);
            String generatedText = report.generatedAt().format(GENERATED_FMT);
            writer.setPageEvent(new FooterPageEvent(generatedText));

            document.open();
            addHeaderBanner(document, report, generatedText);
            addSummaryCards(document, report);
            addSpendingAlerts(document, report);
            addCategoryBreakdown(document, report);
            addBudgetStatus(document, report);
            addTransactionHistory(document, report);
            document.close();
        } catch (DocumentException e) {
            throw new IllegalStateException("Failed to generate PDF report.", e);
        }

        return out.toByteArray();
    }

    private void addHeaderBanner(Document doc, MonthlyReport report, String generatedText) throws DocumentException {
        PdfPTable banner = new PdfPTable(new float[]{60f, 40f});
        banner.setWidthPercentage(100);
        banner.setSpacingAfter(14);

        PdfPCell left = new PdfPCell();
        left.setBackgroundColor(BRAND_VIOLET);
        left.setBorder(Rectangle.NO_BORDER);
        left.setPadding(16);
        left.setVerticalAlignment(Element.ALIGN_MIDDLE);
        Paragraph brand = new Paragraph("Finora", BRAND_FONT);
        brand.setSpacingAfter(2);
        Paragraph subtitle = new Paragraph("Monthly Financial Report", HEADER_SUB_FONT);
        left.addElement(brand);
        left.addElement(subtitle);

        PdfPCell right = new PdfPCell();
        right.setBackgroundColor(BRAND_VIOLET);
        right.setBorder(Rectangle.NO_BORDER);
        right.setPadding(16);
        right.setVerticalAlignment(Element.ALIGN_MIDDLE);

        Paragraph period = new Paragraph("Period: " + report.month().format(MONTH_LABEL),
                new Font(Font.HELVETICA, 10.5f, Font.BOLD, Color.WHITE));
        period.setAlignment(Element.ALIGN_RIGHT);
        period.setSpacingAfter(4);
        Paragraph gen = new Paragraph("Generated: " + generatedText, HEADER_META_FONT);
        gen.setAlignment(Element.ALIGN_RIGHT);
        Paragraph currencyNote = new Paragraph("Currency: INR (Rs.)", HEADER_META_FONT);
        currencyNote.setAlignment(Element.ALIGN_RIGHT);
        right.addElement(period);
        right.addElement(gen);
        right.addElement(currencyNote);

        banner.addCell(left);
        banner.addCell(right);
        doc.add(banner);
    }

    private void addSummaryCards(Document doc, MonthlyReport report) throws DocumentException {
        doc.add(sectionTitle("Monthly Summary"));

        PdfPTable cards = new PdfPTable(new float[]{1f, 0.04f, 1f, 0.04f, 1f});
        cards.setWidthPercentage(100);
        cards.setSpacingAfter(14);

        String savingsNote;
        if (report.totalIncome().compareTo(BigDecimal.ZERO) > 0) {
            BigDecimal rate = report.balance()
                    .multiply(new BigDecimal("100"))
                    .divide(report.totalIncome(), 1, RoundingMode.HALF_UP);
            savingsNote = "Savings rate: " + rate.stripTrailingZeros().toPlainString() + "%";
        } else {
            savingsNote = report.balance().compareTo(BigDecimal.ZERO) < 0 ? "Deficit this month" : "No income recorded";
        }

        cards.addCell(kpiCard("TOTAL INCOME", formatInr(report.totalIncome()), "All income entries", KPI_VALUE_INCOME, GREEN));
        cards.addCell(spacerCell());
        cards.addCell(kpiCard("TOTAL EXPENSES", formatInr(report.totalExpenses()), "All expense entries", KPI_VALUE_EXPENSE, RED));
        cards.addCell(spacerCell());
        cards.addCell(kpiCard("REMAINING BALANCE / SAVINGS", formatInr(report.balance()), savingsNote,
                report.balance().compareTo(BigDecimal.ZERO) < 0 ? KPI_VALUE_EXPENSE : KPI_VALUE_BALANCE,
                report.balance().compareTo(BigDecimal.ZERO) < 0 ? RED : BRAND_VIOLET));

        doc.add(cards);
    }

    private void addSpendingAlerts(Document doc, MonthlyReport report) throws DocumentException {
        doc.add(sectionTitle("Smart Spending Alerts"));

        List<SpendingAlert> active = report.activeAlerts();
        if (report.budgetStatuses().isEmpty()) {
            doc.add(noticeBox("No monthly category budgets configured.", LAVENDER_BG, MUTED, BORDER_LIGHT));
            return;
        }
        if (active.isEmpty()) {
            doc.add(noticeBox(
                    "All budgeted categories are on track (below 80% of monthly limits) for "
                            + report.month().format(MONTH_LABEL) + ".",
                    GREEN_BG, GREEN, GREEN));
            return;
        }

        PdfPTable alertTable = new PdfPTable(1);
        alertTable.setWidthPercentage(100);
        alertTable.setSpacingAfter(12);

        for (SpendingAlert alert : active) {
            boolean exceeded = SpendingAlert.STATUS_EXCEEDED.equals(alert.status());
            Color bg = exceeded ? RED_BG : AMBER_BG;
            Color fg = exceeded ? RED : AMBER;
            String label = exceeded ? "EXCEEDED (>100%)" : "ALERT (>=80%)";
            String safeMessage = sanitizeForPdf(alert.message());

            PdfPCell cell = new PdfPCell(new Phrase(label + "  -  " + safeMessage,
                    new Font(Font.HELVETICA, 8.5f, Font.BOLD, fg)));
            cell.setBackgroundColor(bg);
            cell.setPaddingTop(7);
            cell.setPaddingBottom(7);
            cell.setPaddingLeft(10);
            cell.setPaddingRight(10);
            cell.setBorder(Rectangle.LEFT | Rectangle.BOTTOM);
            cell.setBorderColorLeft(fg);
            cell.setBorderWidthLeft(3f);
            cell.setBorderColorBottom(Color.WHITE);
            cell.setBorderWidthBottom(3f);
            alertTable.addCell(cell);
        }

        doc.add(alertTable);
    }

    private void addCategoryBreakdown(Document doc, MonthlyReport report) throws DocumentException {
        doc.add(sectionTitle("Category-wise Expense Breakdown"));

        PdfPTable table = new PdfPTable(new float[]{42f, 16f, 24f, 18f});
        table.setWidthPercentage(100);
        table.setHeaderRows(1);
        table.setSpacingAfter(14);

        table.addCell(headerCell("Category", Element.ALIGN_LEFT));
        table.addCell(headerCell("Transactions", Element.ALIGN_RIGHT));
        table.addCell(headerCell("Amount Spent", Element.ALIGN_RIGHT));
        table.addCell(headerCell("Share (%)", Element.ALIGN_RIGHT));

        List<MonthlyReport.CategoryBreakdown> rows = report.categoryBreakdown();
        if (rows.isEmpty()) {
            table.addCell(emptyRowCell("No expenses recorded for " + report.month().format(MONTH_LABEL) + ".", 4));
        } else {
            int idx = 0;
            int totalCount = 0;
            for (MonthlyReport.CategoryBreakdown row : rows) {
                Color bg = (idx++ % 2 == 1) ? STRIPE_BG : Color.WHITE;
                totalCount += row.count();
                table.addCell(dataCell(row.category(), Element.ALIGN_LEFT, bg, CELL_FONT));
                table.addCell(dataCell(String.valueOf(row.count()), Element.ALIGN_RIGHT, bg, CELL_FONT));
                table.addCell(dataCell(formatInr(row.total()), Element.ALIGN_RIGHT, bg, CELL_FONT));
                table.addCell(dataCell(row.percentShare().toPlainString() + "%", Element.ALIGN_RIGHT, bg, CELL_FONT));
            }
            table.addCell(dataCell("Total Expenses", Element.ALIGN_LEFT, LAVENDER_BG, CELL_BOLD));
            table.addCell(dataCell(String.valueOf(totalCount), Element.ALIGN_RIGHT, LAVENDER_BG, CELL_BOLD));
            table.addCell(dataCell(formatInr(report.totalExpenses()), Element.ALIGN_RIGHT, LAVENDER_BG, CELL_BOLD));
            table.addCell(dataCell("100.0%", Element.ALIGN_RIGHT, LAVENDER_BG, CELL_BOLD));
        }

        doc.add(table);
    }

    private void addBudgetStatus(Document doc, MonthlyReport report) throws DocumentException {
        doc.add(sectionTitle("Monthly Category Budget Status"));

        PdfPTable table = new PdfPTable(new float[]{22f, 17f, 17f, 18f, 11f, 15f});
        table.setWidthPercentage(100);
        table.setHeaderRows(1);
        table.setSpacingAfter(14);

        table.addCell(headerCell("Category", Element.ALIGN_LEFT));
        table.addCell(headerCell("Budget", Element.ALIGN_RIGHT));
        table.addCell(headerCell("Spent", Element.ALIGN_RIGHT));
        table.addCell(headerCell("Remaining", Element.ALIGN_RIGHT));
        table.addCell(headerCell("Used", Element.ALIGN_RIGHT));
        table.addCell(headerCell("Status", Element.ALIGN_CENTER));

        List<SpendingAlert> budgets = report.budgetStatuses();
        if (budgets.isEmpty()) {
            table.addCell(emptyRowCell("No monthly category budgets set.", 6));
        } else {
            int idx = 0;
            for (SpendingAlert b : budgets) {
                Color bg = (idx++ % 2 == 1) ? STRIPE_BG : Color.WHITE;
                Color statusColor = SpendingAlert.STATUS_EXCEEDED.equals(b.status()) ? RED
                        : SpendingAlert.STATUS_WARNING.equals(b.status()) ? AMBER : GREEN;
                String statusLabel = SpendingAlert.STATUS_EXCEEDED.equals(b.status()) ? "Over budget"
                        : SpendingAlert.STATUS_WARNING.equals(b.status()) ? "Near limit" : "On track";

                Font statusFont = new Font(Font.HELVETICA, 8.2f, Font.BOLD, statusColor);
                Font remFont = b.remaining().compareTo(BigDecimal.ZERO) < 0
                        ? new Font(Font.HELVETICA, 8.5f, Font.BOLD, RED) : CELL_FONT;

                table.addCell(dataCell(b.category(), Element.ALIGN_LEFT, bg, CELL_BOLD));
                table.addCell(dataCell(formatInr(b.monthlyLimit()), Element.ALIGN_RIGHT, bg, CELL_FONT));
                table.addCell(dataCell(formatInr(b.spent()), Element.ALIGN_RIGHT, bg, CELL_FONT));
                table.addCell(dataCell(formatInr(b.remaining()), Element.ALIGN_RIGHT, bg, remFont));
                table.addCell(dataCell(b.percentUsed().toPlainString() + "%", Element.ALIGN_RIGHT, bg, CELL_FONT));
                table.addCell(dataCell(statusLabel, Element.ALIGN_CENTER, bg, statusFont));
            }
        }

        doc.add(table);
    }

    private void addTransactionHistory(Document doc, MonthlyReport report) throws DocumentException {
        doc.add(sectionTitle("Complete Transaction History (" + report.transactions().size() + ")"));

        PdfPTable table = new PdfPTable(new float[]{14f, 11f, 17f, 18f, 40f});
        table.setWidthPercentage(100);
        table.setHeaderRows(1);
        table.setSpacingAfter(8);

        table.addCell(headerCell("Date", Element.ALIGN_LEFT));
        table.addCell(headerCell("Type", Element.ALIGN_LEFT));
        table.addCell(headerCell("Category", Element.ALIGN_LEFT));
        table.addCell(headerCell("Amount", Element.ALIGN_RIGHT));
        table.addCell(headerCell("Note", Element.ALIGN_LEFT));

        List<Transaction> txs = report.transactions();
        if (txs.isEmpty()) {
            table.addCell(emptyRowCell("No transactions recorded for " + report.month().format(MONTH_LABEL) + ".", 5));
        } else {
            int idx = 0;
            for (Transaction t : txs) {
                Color bg = (idx++ % 2 == 1) ? STRIPE_BG : Color.WHITE;
                boolean isIncome = "INCOME".equals(t.type());
                Font typeFont = new Font(Font.HELVETICA, 8.3f, Font.BOLD, isIncome ? GREEN : RED);
                String note = (t.note() == null || t.note().isBlank()) ? "-" : sanitizeForPdf(t.note().trim());

                table.addCell(dataCell(t.date(), Element.ALIGN_LEFT, bg, CELL_FONT));
                table.addCell(dataCell(isIncome ? "Income" : "Expense", Element.ALIGN_LEFT, bg, typeFont));
                table.addCell(dataCell(sanitizeForPdf(t.category()), Element.ALIGN_LEFT, bg, CELL_FONT));
                table.addCell(dataCell(formatInr(t.amount()), Element.ALIGN_RIGHT, bg, typeFont));
                table.addCell(dataCell(note, Element.ALIGN_LEFT, bg, CELL_FONT));
            }
        }

        doc.add(table);
    }

    private Paragraph sectionTitle(String text) {
        Paragraph p = new Paragraph(text, SECTION_FONT);
        p.setSpacingBefore(6);
        p.setSpacingAfter(6);
        return p;
    }

    private PdfPCell kpiCard(String label, String value, String note, Font valueFont, Color accent) {
        PdfPCell cell = new PdfPCell();
        cell.setBackgroundColor(Color.WHITE);
        cell.setBorder(Rectangle.BOX);
        cell.setBorderColor(BORDER_LIGHT);
        cell.setBorderWidth(0.75f);
        cell.setBorderColorTop(accent);
        cell.setBorderWidthTop(2.5f);
        cell.setPadding(10);

        Paragraph lbl = new Paragraph(label, KPI_LABEL_FONT);
        lbl.setSpacingAfter(4);
        Paragraph val = new Paragraph(value, valueFont);
        val.setSpacingAfter(3);
        Paragraph sub = new Paragraph(note, KPI_NOTE_FONT);

        cell.addElement(lbl);
        cell.addElement(val);
        cell.addElement(sub);
        return cell;
    }

    private PdfPCell spacerCell() {
        PdfPCell cell = new PdfPCell();
        cell.setBorder(Rectangle.NO_BORDER);
        return cell;
    }

    private PdfPTable noticeBox(String message, Color bg, Color fg, Color accent) {
        PdfPTable table = new PdfPTable(1);
        table.setWidthPercentage(100);
        table.setSpacingAfter(12);

        PdfPCell cell = new PdfPCell(new Phrase(sanitizeForPdf(message),
                new Font(Font.HELVETICA, 8.8f, Font.NORMAL, fg)));
        cell.setBackgroundColor(bg);
        cell.setPaddingTop(8);
        cell.setPaddingBottom(8);
        cell.setPaddingLeft(10);
        cell.setPaddingRight(10);
        cell.setBorder(Rectangle.LEFT);
        cell.setBorderColorLeft(accent);
        cell.setBorderWidthLeft(3f);
        table.addCell(cell);
        return table;
    }

    private PdfPCell headerCell(String text, int align) {
        PdfPCell cell = new PdfPCell(new Phrase(text, TH_FONT));
        cell.setBackgroundColor(LAVENDER_BG);
        cell.setHorizontalAlignment(align);
        cell.setVerticalAlignment(Element.ALIGN_MIDDLE);
        cell.setPadding(6);
        cell.setBorder(Rectangle.BOTTOM);
        cell.setBorderColor(BRAND_VIOLET);
        cell.setBorderWidthBottom(1f);
        return cell;
    }

    private PdfPCell dataCell(String text, int align, Color bg, Font font) {
        PdfPCell cell = new PdfPCell(new Phrase(text, font));
        cell.setBackgroundColor(bg);
        cell.setHorizontalAlignment(align);
        cell.setVerticalAlignment(Element.ALIGN_MIDDLE);
        cell.setPaddingTop(5.5f);
        cell.setPaddingBottom(5.5f);
        cell.setPaddingLeft(6);
        cell.setPaddingRight(6);
        cell.setBorder(Rectangle.BOTTOM);
        cell.setBorderColor(BORDER_LIGHT);
        cell.setBorderWidthBottom(0.5f);
        return cell;
    }

    private PdfPCell emptyRowCell(String message, int colspan) {
        PdfPCell cell = new PdfPCell(new Phrase(message, MUTED_FONT));
        cell.setColspan(colspan);
        cell.setHorizontalAlignment(Element.ALIGN_CENTER);
        cell.setPadding(10);
        cell.setBorder(Rectangle.BOTTOM);
        cell.setBorderColor(BORDER_LIGHT);
        return cell;
    }

    static String formatInr(BigDecimal amount) {
        BigDecimal value = (amount == null ? BigDecimal.ZERO : amount).setScale(2, RoundingMode.HALF_UP);
        boolean negative = value.compareTo(BigDecimal.ZERO) < 0;
        NumberFormat fmt = NumberFormat.getNumberInstance(new Locale("en", "IN"));
        fmt.setMinimumFractionDigits(2);
        fmt.setMaximumFractionDigits(2);
        return (negative ? "-Rs. " : "Rs. ") + fmt.format(value.abs());
    }

    static String sanitizeForPdf(String text) {
        if (text == null) {
            return "";
        }
        return text.replace("\u20B9", "Rs. ");
    }

    private static class FooterPageEvent extends PdfPageEventHelper {
        private final String generatedText;

        FooterPageEvent(String generatedText) {
            this.generatedText = generatedText;
        }

        @Override
        public void onEndPage(PdfWriter writer, Document document) {
            PdfContentByte cb = writer.getDirectContent();
            float left = document.left();
            float right = document.right();
            float y = document.bottom() - 16;

            cb.saveState();
            cb.setColorStroke(BORDER_LIGHT);
            cb.setLineWidth(0.5f);
            cb.moveTo(left, y + 10);
            cb.lineTo(right, y + 10);
            cb.stroke();
            cb.restoreState();

            ColumnText.showTextAligned(
                    cb,
                    Element.ALIGN_LEFT,
                    new Phrase("Finora Personal Finance Tracker  |  Generated " + generatedText, FOOTER_FONT),
                    left,
                    y,
                    0
            );
            ColumnText.showTextAligned(
                    cb,
                    Element.ALIGN_RIGHT,
                    new Phrase("Page " + writer.getPageNumber(), FOOTER_FONT),
                    right,
                    y,
                    0
            );
        }
    }
}
