package com.scraper;

import java.util.List;
import java.util.Map;

/**
 * Minimal, dependency-free JSON serializer for API responses.
 */
public final class JsonUtil {

    private JsonUtil() {
    }

    public static String escape(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(value.length() + 16);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        return sb.toString();
    }

    public static String quote(String value) {
        return value == null ? "null" : "\"" + escape(value) + "\"";
    }

    public static String productToJson(Product p) {
        return "{"
                + "\"id\":" + p.id()
                + ",\"name\":" + quote(p.name())
                + ",\"price\":" + String.format(java.util.Locale.US, "%.2f", p.price())
                + ",\"currency\":" + quote(p.currency())
                + ",\"formattedPrice\":" + quote(p.formattedPrice())
                + ",\"rating\":" + p.rating()
                + ",\"ratingText\":" + quote(p.ratingText())
                + ",\"availability\":" + quote(p.availability())
                + ",\"category\":" + quote(p.category())
                + ",\"productUrl\":" + quote(p.productUrl())
                + ",\"imageUrl\":" + quote(p.imageUrl())
                + "}";
    }

    public static String productsToJsonArray(List<Product> products) {
        StringBuilder sb = new StringBuilder(products.size() * 256);
        sb.append('[');
        for (int i = 0; i < products.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(productToJson(products.get(i)));
        }
        sb.append(']');
        return sb.toString();
    }

    public static String categoriesToJsonArray(List<BookScraper.Category> categories) {
        StringBuilder sb = new StringBuilder(categories.size() * 96);
        sb.append('[');
        for (int i = 0; i < categories.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            BookScraper.Category c = categories.get(i);
            sb.append("{\"name\":").append(quote(c.name()))
              .append(",\"url\":").append(quote(c.url()))
              .append('}');
        }
        sb.append(']');
        return sb.toString();
    }

    public static String objectOf(Map<String, String> rawFields) {
        StringBuilder sb = new StringBuilder("{");
        boolean first = true;
        for (Map.Entry<String, String> entry : rawFields.entrySet()) {
            if (!first) {
                sb.append(',');
            }
            first = false;
            sb.append(quote(entry.getKey())).append(':').append(entry.getValue());
        }
        sb.append('}');
        return sb.toString();
    }
}
