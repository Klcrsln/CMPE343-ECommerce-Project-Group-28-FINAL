package util;

import com.lowagie.text.Document;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.Rectangle;
import com.lowagie.text.pdf.BaseFont;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import model.LoyaltyTier;
import model.Order;
import model.OrderItem;

import java.awt.Color;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;
import java.time.format.DateTimeFormatter;

/**
 * Generates Turkish-character PDF invoices using OpenPDF (Cp1254 encoding) and formats CLOB invoice text
 * stored in the {@code invoices} MySQL table.
 */
public final class PdfInvoiceGenerator {

    /** Stands before the delivery address in the invoice text. */
    public static final String ADDRESS_TITLE = "Teslimat Adresi: ";

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");
    private static final Color BRAND_INK = new Color(0x1C, 0x1B, 0x19);
    private static final Color ACCENT_CLAY = new Color(0x9E, 0x5A, 0x3C);
    private static final Color LIGHT_BG = new Color(0xF6, 0xF3, 0xEE);
    private static final Color BORDER = new Color(0xE4, 0xDF, 0xD7);

    private PdfInvoiceGenerator() {
    }

    /**
     * Builds the character large object (CLOB) text stored in the database for an order invoice.
     *
     * @param order completed order
     * @param customerFullName customer's full name
     * @return formatted Turkish invoice text
     */
    public static String buildInvoiceClob(Order order, String customerFullName) {
        StringBuilder sb = new StringBuilder();
        String dateStr = order.getCreatedAt() != null ? order.getCreatedAt().format(FMT) : "";
        sb.append("HEPSİTREND E-TİCARET A.Ş. - E-FATURA (CLOB KAYDI)\n");
        sb.append("========================================================\n");
        sb.append("Fatura No      : ").append(order.getInvoiceNumber()).append("\n");
        sb.append("Sipariş No     : #").append(order.getOrderId()).append("\n");
        sb.append("Müşteri        : ").append(customerFullName).append("\n");
        sb.append("Tarih          : ").append(dateStr).append("\n");
        sb.append("Ödeme Yöntemi  : ").append("WALLET".equals(order.getPaymentMethod()) ? "Cüzdan Bakiyesi" : "Kredi / Banka Kartı").append("\n");
        sb.append(ADDRESS_TITLE).append(order.getDeliveryAddress()).append("\n");
        sb.append("--------------------------------------------------------\n");
        for (OrderItem item : order.getItems()) {
            sb.append(String.format("- %s | Satıcı: %s | Adet: %d | Birim: %s | KDV: %%%s | Toplam: %s%n",
                    item.getInvoiceName(), item.getSellerName(), item.getQuantity(),
                    money(item.getUnitPriceSnapshot()),
                    item.getVatRateSnapshot().stripTrailingZeros().toPlainString(),
                    money(item.getLineTotal())));
        }
        sb.append("--------------------------------------------------------\n");
        sb.append("Ara Toplam        : ").append(money(order.getSubtotalAmount())).append("\n");
        sb.append("KDV Toplamı       : ").append(money(order.getVatAmount())).append("\n");
        if (order.getCampaignDiscount().signum() > 0) {
            sb.append("Kampanya İndirimi : -").append(money(order.getCampaignDiscount())).append("\n");
        }
        if (order.getLoyaltyDiscount().signum() > 0) {
            sb.append(loyaltyLabel(order)).append(" : -").append(money(order.getLoyaltyDiscount())).append("\n");
        }
        if (order.getCouponDiscount().signum() > 0) {
            sb.append("Kupon İndirimi    : -").append(money(order.getCouponDiscount())).append("\n");
        }
        sb.append("Kargo Ücreti      : ").append(money(order.getShippingFee())).append("\n");
        sb.append("GENEL TOPLAM      : ").append(money(order.getTotalAmount())).append("\n");
        return sb.toString();
    }

    /**
     * Saves the PDF invoice of a finished order in the folder {@code HepsiTrend Faturalar} of the user's home directory.
     *
     * @param order order with items and invoice number
     * @param customerFullName customer's full name
     * @return saved file, named after the invoice number
     * @throws Exception if the folder or the file cannot be written
     */
    public static File saveInvoice(Order order, String customerFullName) throws Exception {
        Path folder = Files.createDirectories(Path.of(System.getProperty("user.home"), "HepsiTrend Faturalar"));
        File file = folder.resolve(order.getInvoiceNumber() + ".pdf").toFile();
        exportPdf(order, customerFullName, file);
        return file;
    }

    /**
     * Exports a formatted Turkish PDF invoice to the target file path.
     *
     * @param order order with items and pricing
     * @param customerFullName customer's full name
     * @param targetFile destination PDF file
     * @throws Exception if writing fails
     */
    public static void exportPdf(Order order, String customerFullName, File targetFile) throws Exception {
        Document doc = new Document(PageSize.A4, 42, 42, 40, 40);
        try (FileOutputStream fos = new FileOutputStream(targetFile)) {
            PdfWriter.getInstance(doc, fos);
            doc.open();

            BaseFont bfRegular = font("Arial.ttf", BaseFont.HELVETICA);
            BaseFont bfBold = font("Arial Bold.ttf", BaseFont.HELVETICA_BOLD);

            Font brandFont = new Font(bfBold, 21, Font.NORMAL, BRAND_INK);
            Font titleFont = new Font(bfBold, 11, Font.NORMAL, ACCENT_CLAY);
            Font boldFont = new Font(bfBold, 10, Font.NORMAL, BRAND_INK);
            Font bodyFont = new Font(bfRegular, 10, Font.NORMAL, new Color(72, 68, 63));

            Paragraph brand = new Paragraph("HepsiTrend", brandFont);
            doc.add(brand);
            Paragraph sub = new Paragraph("E-Arşiv Elektronik Fatura Belgesi", titleFont);
            sub.setSpacingAfter(16);
            doc.add(sub);

            PdfPTable meta = new PdfPTable(2);
            meta.setWidthPercentage(100);
            meta.setSpacingAfter(18);
            String dateStr = order.getCreatedAt() != null ? order.getCreatedAt().format(FMT) : "-";
            String invNo = order.getInvoiceNumber() != null ? order.getInvoiceNumber() : String.format("HT-%05d", order.getOrderId());

            addMetaCell(meta, "Fatura No: " + invNo + "\nSipariş No: #" + order.getOrderId() + "\nTarih: " + dateStr, bodyFont);
            addMetaCell(meta, "Alıcı: " + customerFullName
                    + "\nÖdeme: " + ("WALLET".equals(order.getPaymentMethod()) ? "Cüzdan Bakiyesi" : "Kredi Kartı")
                    + "\nAdres: " + order.getDeliveryAddress(), bodyFont);
            doc.add(meta);

            if (order.getItems() != null && !order.getItems().isEmpty()) {
                PdfPTable table = new PdfPTable(new float[]{3.6f, 1.9f, 0.9f, 1.6f, 0.9f, 1.8f});
                table.setWidthPercentage(100);
                table.setSpacingAfter(16);

                String[] headers = {"Ürün Adı", "Satıcı", "Adet", "Birim Fiyat", "KDV", "Satır Toplamı"};
                for (String h : headers) {
                    PdfPCell hc = new PdfPCell(new Phrase(h, boldFont));
                    hc.setBackgroundColor(LIGHT_BG);
                    hc.setBorderColor(BORDER);
                    hc.setPadding(8);
                    table.addCell(hc);
                }

                for (OrderItem item : order.getItems()) {
                    addDataCell(table, item.getInvoiceName(), bodyFont);
                    addDataCell(table, item.getSellerName(), bodyFont);
                    addDataCell(table, String.valueOf(item.getQuantity()), bodyFont);
                    addDataCell(table, money(item.getUnitPriceSnapshot()), bodyFont);
                    addDataCell(table, "%" + item.getVatRateSnapshot().stripTrailingZeros().toPlainString(), bodyFont);
                    addDataCell(table, money(item.getLineTotal()), boldFont);
                }
                doc.add(table);
            } else if (order.getInvoiceClob() != null) {
                Paragraph clobPara = new Paragraph(order.getInvoiceClob(), bodyFont);
                clobPara.setSpacingAfter(16);
                doc.add(clobPara);
            }

            PdfPTable totals = new PdfPTable(new float[]{3.5f, 1.5f});
            totals.setWidthPercentage(55);
            totals.setHorizontalAlignment(Element.ALIGN_RIGHT);
            addTotalRow(totals, "Ara Toplam", money(order.getSubtotalAmount()), bodyFont);
            addTotalRow(totals, "KDV Toplamı", money(order.getVatAmount()), bodyFont);
            if (order.getCampaignDiscount().signum() > 0) {
                addTotalRow(totals, "Kampanya İndirimi", "-" + money(order.getCampaignDiscount()), bodyFont);
            }
            if (order.getLoyaltyDiscount().signum() > 0) {
                addTotalRow(totals, loyaltyLabel(order), "-" + money(order.getLoyaltyDiscount()), bodyFont);
            }
            if (order.getCouponDiscount().signum() > 0) {
                addTotalRow(totals, "Kupon İndirimi", "-" + money(order.getCouponDiscount()), bodyFont);
            }
            addTotalRow(totals, "Kargo Ücreti", money(order.getShippingFee()), bodyFont);
            addTotalRow(totals, "GENEL TOPLAM", money(order.getTotalAmount()), boldFont);
            doc.add(totals);

            Paragraph footer = new Paragraph("\nHepsiTrend'i tercih ettiğiniz için teşekkür ederiz.", bodyFont);
            footer.setSpacingBefore(24);
            doc.add(footer);
            doc.close();
        }
    }

    /**
     * Exports the slip a carrier takes along: recipient, address, products and a place for the signature.
     * It shows no prices, because the order is already paid.
     *
     * @param order accepted order with items
     * @param targetFile destination PDF file
     * @throws Exception if writing fails
     */
    public static void exportDeliverySlip(Order order, File targetFile) throws Exception {
        Document doc = new Document(PageSize.A5, 34, 34, 32, 32);
        try (FileOutputStream fos = new FileOutputStream(targetFile)) {
            PdfWriter.getInstance(doc, fos);
            doc.open();
            BaseFont regular = font("Arial.ttf", BaseFont.HELVETICA);
            BaseFont bold = font("Arial Bold.ttf", BaseFont.HELVETICA_BOLD);
            Font titleFont = new Font(bold, 17, Font.NORMAL, BRAND_INK);
            Font bigFont = new Font(bold, 13, Font.NORMAL, BRAND_INK);
            Font boldFont = new Font(bold, 10, Font.NORMAL, BRAND_INK);
            Font bodyFont = new Font(regular, 10, Font.NORMAL, BRAND_INK);

            doc.add(new Paragraph("HepsiTrend  ·  " + I18n.t("slip.title"), titleFont));
            Paragraph info = new Paragraph(I18n.t("slip.order") + ": #" + order.getOrderId()
                    + "    " + I18n.t("slip.date") + ": " + order.getCreatedAt().format(FMT)
                    + "\n" + I18n.t("slip.carrier") + ": " + order.getCarrierName(), bodyFont);
            info.setSpacingAfter(14);
            doc.add(info);

            doc.add(new Paragraph(I18n.t("slip.recipient"), boldFont));
            doc.add(new Paragraph(order.getBuyerName(), bigFont));
            Paragraph addressTitle = new Paragraph(I18n.t("slip.address"), boldFont);
            addressTitle.setSpacingBefore(8);
            doc.add(addressTitle);
            Paragraph address = new Paragraph(order.getDeliveryAddress(), bigFont);
            address.setSpacingAfter(16);
            doc.add(address);

            PdfPTable products = new PdfPTable(new float[]{5, 1});
            products.setWidthPercentage(100);
            products.setSpacingAfter(12);
            addDataCell(products, I18n.t("slip.product"), boldFont);
            addDataCell(products, I18n.t("slip.quantity"), boldFont);
            for (OrderItem item : order.getItems()) {
                addDataCell(products, item.getDisplayName(), bodyFont);
                addDataCell(products, String.valueOf(item.getQuantity()), bodyFont);
            }
            doc.add(products);
            doc.add(new Paragraph(I18n.t("slip.payment"), bodyFont));

            PdfPTable signature = new PdfPTable(2);
            signature.setWidthPercentage(100);
            signature.setSpacingBefore(18);
            addDataCell(signature, I18n.t("slip.received") + "\n\n\n\n", bodyFont);
            addDataCell(signature, I18n.t("slip.delivered") + "\n\n\n\n", bodyFont);
            doc.add(signature);
            doc.close();
        }
    }

    /** @return amount such as {@code 2.499,90 TL}, written like in the application */
    private static String money(BigDecimal amount) {
        return new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(new Locale("tr", "TR"))).format(amount) + " TL";
    }

    /** Names the loyalty discount with the level that gave it, such as {@code Sadakat İndirimi (Premium %8)}. */
    private static String loyaltyLabel(Order order) {
        BigDecimal base = order.getSubtotalAmount().add(order.getVatAmount()).subtract(order.getCampaignDiscount());
        LoyaltyTier tier = LoyaltyTier.ofDiscount(order.getLoyaltyDiscount(), base);
        return "Sadakat İndirimi" + (tier == null ? "" : " (" + tier.getTitle() + " %" + tier.getPercent() + ")");
    }

    private static void addMetaCell(PdfPTable t, String text, Font f) {
        PdfPCell c = new PdfPCell(new Phrase(text, f));
        c.setBackgroundColor(LIGHT_BG);
        c.setBorderColor(BORDER);
        c.setPadding(10);
        c.setLeading(0, 1.45f);
        t.addCell(c);
    }

    private static void addDataCell(PdfPTable t, String text, Font f) {
        PdfPCell c = new PdfPCell(new Phrase(text, f));
        c.setBorderColor(BORDER);
        c.setPadding(7);
        t.addCell(c);
    }

    private static void addTotalRow(PdfPTable t, String label, String value, Font f) {
        PdfPCell l = new PdfPCell(new Phrase(label, f));
        l.setBorder(Rectangle.BOTTOM);
        l.setBorderColor(BORDER);
        l.setPadding(6);
        t.addCell(l);

        PdfPCell v = new PdfPCell(new Phrase(value, f));
        v.setHorizontalAlignment(Element.ALIGN_RIGHT);
        v.setBorder(Rectangle.BOTTOM);
        v.setBorderColor(BORDER);
        v.setPadding(6);
        t.addCell(v);
    }

    /** Embeds the system's Arial so that ş, ğ and İ appear in every PDF viewer. */
    private static BaseFont font(String macName, String fallback) throws Exception {
        String windowsName = macName.equals("Arial.ttf") ? "arial.ttf" : "arialbd.ttf";
        for (String path : new String[]{"/System/Library/Fonts/Supplemental/" + macName, "C:/Windows/Fonts/" + windowsName}) {
            if (new File(path).exists()) return BaseFont.createFont(path, BaseFont.IDENTITY_H, BaseFont.EMBEDDED);
        }
        return BaseFont.createFont(fallback, "Cp1254", BaseFont.NOT_EMBEDDED);
    }
}
