package com.scraper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * RFC 4180 CSV writer/reader using UTF-8 with BOM so spreadsheet apps
 * (such as Microsoft Excel) display currency symbols like £ properly.
 */
public final class CsvWriter {

    private static final String UTF8_BOM = "\uFEFF";
    private static final String HEADER = "ID,Name,Price,Currency,Rating,Rating Text,Availability,Category,Product URL,Image URL";

    private CsvWriter() {
    }

    public static String toCsv(List<Product> products) {
        StringBuilder sb = new StringBuilder(products.size() * 160 + 128);
        sb.append(UTF8_BOM);
        sb.append(HEADER).append("\r\n");
        for (Product p : products) {
            sb.append(p.id()).append(',')
              .append(escapeField(p.name())).append(',')
              .append(String.format(Locale.US, "%.2f", p.price())).append(',')
              .append(escapeField(p.currency())).append(',')
              .append(p.rating()).append(',')
              .append(escapeField(p.ratingText())).append(',')
              .append(escapeField(p.availability())).append(',')
              .append(escapeField(p.category())).append(',')
              .append(escapeField(p.productUrl())).append(',')
              .append(escapeField(p.imageUrl()))
              .append("\r\n");
        }
        return sb.toString();
    }

    public static Path writeToFile(List<Product> products, Path outputPath) throws IOException {
        Path parent = outputPath.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Files.writeString(outputPath, toCsv(products), StandardCharsets.UTF_8);
        return outputPath;
    }

    public static List<Product> readFromFile(Path inputPath) throws IOException {
        List<Product> products = new ArrayList<>();
        if (!Files.exists(inputPath)) {
            return products;
        }
        String content = Files.readString(inputPath, StandardCharsets.UTF_8);
        if (content.startsWith(UTF8_BOM)) {
            content = content.substring(1);
        }
        List<List<String>> rows = parseCsv(content);
        for (int i = 1; i < rows.size(); i++) {
            List<String> cols = rows.get(i);
            if (cols.size() < 10) {
                continue;
            }
            try {
                int id = Integer.parseInt(cols.get(0).trim());
                double price = Double.parseDouble(cols.get(2).trim());
                int rating = Integer.parseInt(cols.get(4).trim());
                products.add(new Product(
                        id,
                        cols.get(1),
                        price,
                        cols.get(3),
                        rating,
                        cols.get(5),
                        cols.get(6),
                        cols.get(7),
                        cols.get(8),
                        cols.get(9)
                ));
            } catch (NumberFormatException ignored) {
                // Skip malformed row
            }
        }
        return products;
    }

    private static String escapeField(String value) {
        if (value == null) {
            return "";
        }
        // Defend against CSV formula injection in spreadsheet tools for text fields
        String safe = value;
        boolean needsQuotes = safe.contains(",") || safe.contains("\"")
                || safe.contains("\n") || safe.contains("\r");
        if (needsQuotes) {
            return "\"" + safe.replace("\"", "\"\"") + "\"";
        }
        return safe;
    }

    private static List<List<String>> parseCsv(String csv) {
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean inQuotes = false;

        for (int i = 0; i < csv.length(); i++) {
            char c = csv.charAt(i);
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < csv.length() && csv.charAt(i + 1) == '"') {
                        field.append('"');
                        i++;
                    } else {
                        inQuotes = false;
                    }
                } else {
                    field.append(c);
                }
            } else {
                if (c == '"') {
                    inQuotes = true;
                } else if (c == ',') {
                    row.add(field.toString());
                    field.setLength(0);
                } else if (c == '\r') {
                    if (i + 1 < csv.length() && csv.charAt(i + 1) == '\n') {
                        i++;
                    }
                    row.add(field.toString());
                    field.setLength(0);
                    if (!row.isEmpty()) {
                        rows.add(row);
                    }
                    row = new ArrayList<>();
                } else if (c == '\n') {
                    row.add(field.toString());
                    field.setLength(0);
                    if (!row.isEmpty()) {
                        rows.add(row);
                    }
                    row = new ArrayList<>();
                } else {
                    field.append(c);
                }
            }
        }
        if (field.length() > 0 || !row.isEmpty()) {
            row.add(field.toString());
            rows.add(row);
        }
        return rows;
    }
}
