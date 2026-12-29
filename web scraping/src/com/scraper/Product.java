package com.scraper;

/**
 * Immutable data model representing a single scraped e-commerce product.
 */
public record Product(
        int id,
        String name,
        double price,
        String currency,
        int rating,
        String ratingText,
        String availability,
        String category,
        String productUrl,
        String imageUrl
) {
    public String formattedPrice() {
        return currency + String.format(java.util.Locale.US, "%.2f", price);
    }
}
