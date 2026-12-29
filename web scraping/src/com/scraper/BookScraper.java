package com.scraper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Scrapes product listings and categories from https://books.toscrape.com,
 * a public sandbox e-commerce website created for practicing web scraping.
 */
public class BookScraper {

    public static final String BASE_URL = "https://books.toscrape.com/";
    public static final String DEFAULT_CATEGORY_URL = BASE_URL + "catalogue/page-1.html";
    public static final String DEFAULT_CATEGORY_NAME = "All Books";

    private static final int MAX_ALLOWED_PAGES = 50;
    private static final long POLITE_DELAY_MS = 120;

    private static final Map<String, Integer> RATING_MAP = Map.of(
            "One", 1,
            "Two", 2,
            "Three", 3,
            "Four", 4,
            "Five", 5
    );

    private static final Pattern ARTICLE_PATTERN = Pattern.compile(
            "<article\\s+class=\"product_pod\">(.*?)</article>",
            Pattern.DOTALL | Pattern.CASE_INSENSITIVE
    );

    private static final Pattern TITLE_LINK_PATTERN = Pattern.compile(
            "<h3>\\s*<a\\s+[^>]*href=\"([^\"]+)\"[^>]*title=\"([^\"]+)\"",
            Pattern.DOTALL | Pattern.CASE_INSENSITIVE
    );

    private static final Pattern IMG_PATTERN = Pattern.compile(
            "<img\\s+[^>]*src=\"([^\"]+)\"",
            Pattern.DOTALL | Pattern.CASE_INSENSITIVE
    );

    private static final Pattern RATING_PATTERN = Pattern.compile(
            "<p\\s+class=\"star-rating\\s+(\\w+)\"",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern PRICE_PATTERN = Pattern.compile(
            "<p\\s+class=\"price_color\">\\s*([^<\\d]*?)(\\d+(?:\\.\\d+)?)\\s*</p>",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern AVAILABILITY_PATTERN = Pattern.compile(
            "<p\\s+class=\"instock\\s+availability\">(.*?)</p>",
            Pattern.DOTALL | Pattern.CASE_INSENSITIVE
    );

    private static final Pattern NEXT_PAGE_PATTERN = Pattern.compile(
            "<li\\s+class=\"next\">\\s*<a\\s+href=\"([^\"]+)\"",
            Pattern.DOTALL | Pattern.CASE_INSENSITIVE
    );

    private static final Pattern NAV_LIST_PATTERN = Pattern.compile(
            "<ul\\s+class=\"nav\\s+nav-list\">\\s*<li>.*?<ul>(.*?)</ul>",
            Pattern.DOTALL | Pattern.CASE_INSENSITIVE
    );

    private static final Pattern CATEGORY_LINK_PATTERN = Pattern.compile(
            "<a\\s+href=\"([^\"]+)\"[^>]*>(.*?)</a>",
            Pattern.DOTALL | Pattern.CASE_INSENSITIVE
    );

    private static final Pattern TAG_PATTERN = Pattern.compile("<[^>]+>");
    private static final Pattern NUMERIC_ENTITY_PATTERN = Pattern.compile("&#(x?[0-9a-fA-F]+);");

    private final HttpClient httpClient;

    public record Category(String name, String url) {
    }

    public record ScrapeResult(
            List<Product> products,
            String categoryName,
            String startUrl,
            int pagesScraped,
            long durationMs
    ) {
    }

    public BookScraper() {
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    public List<Category> fetchCategories() throws IOException, InterruptedException {
        String html = fetchHtml(BASE_URL);
        List<Category> categories = new ArrayList<>();
        categories.add(new Category(DEFAULT_CATEGORY_NAME, DEFAULT_CATEGORY_URL));

        Matcher navMatcher = NAV_LIST_PATTERN.matcher(html);
        if (navMatcher.find()) {
            String subList = navMatcher.group(1);
            Matcher linkMatcher = CATEGORY_LINK_PATTERN.matcher(subList);
            URI baseUri = URI.create(BASE_URL);
            while (linkMatcher.find()) {
                String href = linkMatcher.group(1).trim();
                String name = cleanText(linkMatcher.group(2));
                String resolved = baseUri.resolve(href).toString();
                if (!name.isEmpty() && isAllowedUrl(resolved)) {
                    categories.add(new Category(name, resolved));
                }
            }
        }
        return categories;
    }

    public ScrapeResult scrape(String categoryUrl, String categoryName, int maxPages)
            throws IOException, InterruptedException {
        String startUrl = (categoryUrl == null || categoryUrl.isBlank())
                ? DEFAULT_CATEGORY_URL
                : categoryUrl.trim();

        if (!isAllowedUrl(startUrl)) {
            throw new IllegalArgumentException("Only URLs under " + BASE_URL + " are permitted.");
        }

        String resolvedCategory = (categoryName == null || categoryName.isBlank())
                ? DEFAULT_CATEGORY_NAME
                : categoryName.trim();

        int limit = Math.max(1, Math.min(maxPages, MAX_ALLOWED_PAGES));
        long startTime = System.currentTimeMillis();

        List<Product> products = new ArrayList<>();
        String currentUrl = startUrl;
        int pagesScraped = 0;

        while (currentUrl != null && pagesScraped < limit) {
            if (!isAllowedUrl(currentUrl)) {
                break;
            }
            String html = fetchHtml(currentUrl);
            pagesScraped++;

            URI pageUri = URI.create(currentUrl);
            List<Product> pageProducts = parseProducts(html, pageUri, resolvedCategory, products.size() + 1);
            products.addAll(pageProducts);

            Matcher nextMatcher = NEXT_PAGE_PATTERN.matcher(html);
            if (nextMatcher.find() && pagesScraped < limit) {
                String nextHref = nextMatcher.group(1).trim();
                currentUrl = pageUri.resolve(nextHref).toString();
                Thread.sleep(POLITE_DELAY_MS);
            } else {
                currentUrl = null;
            }
        }

        long durationMs = System.currentTimeMillis() - startTime;
        return new ScrapeResult(products, resolvedCategory, startUrl, pagesScraped, durationMs);
    }

    private String fetchHtml(String url) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(20))
                .header("User-Agent", "Mozilla/5.0 (compatible; JavaProductScraper/1.0)")
                .header("Accept", "text/html,application/xhtml+xml")
                .GET()
                .build();

        HttpResponse<String> response = httpClient.send(
                request,
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)
        );

        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IOException("HTTP " + response.statusCode() + " while fetching " + url);
        }
        return response.body();
    }

    private List<Product> parseProducts(String html, URI pageUri, String category, int startId) {
        List<Product> list = new ArrayList<>();
        Matcher articleMatcher = ARTICLE_PATTERN.matcher(html);
        int nextId = startId;

        while (articleMatcher.find()) {
            String block = articleMatcher.group(1);

            Matcher titleMatcher = TITLE_LINK_PATTERN.matcher(block);
            if (!titleMatcher.find()) {
                continue;
            }
            String productHref = decodeEntities(titleMatcher.group(1).trim());
            String name = cleanText(titleMatcher.group(2));
            String productUrl = pageUri.resolve(productHref).toString();

            String imageUrl = "";
            Matcher imgMatcher = IMG_PATTERN.matcher(block);
            if (imgMatcher.find()) {
                String imgHref = decodeEntities(imgMatcher.group(1).trim());
                imageUrl = pageUri.resolve(imgHref).toString();
            }

            String ratingText = "Unrated";
            int rating = 0;
            Matcher ratingMatcher = RATING_PATTERN.matcher(block);
            if (ratingMatcher.find()) {
                ratingText = ratingMatcher.group(1).trim();
                rating = RATING_MAP.getOrDefault(ratingText, 0);
            }

            String currency = "£";
            double price = 0.0;
            Matcher priceMatcher = PRICE_PATTERN.matcher(block);
            if (priceMatcher.find()) {
                String rawCurrency = decodeEntities(priceMatcher.group(1)).trim();
                if (!rawCurrency.isEmpty()) {
                    currency = rawCurrency;
                }
                try {
                    price = Double.parseDouble(priceMatcher.group(2).trim());
                } catch (NumberFormatException ignored) {
                    price = 0.0;
                }
            }

            String availability = "Unknown";
            Matcher availMatcher = AVAILABILITY_PATTERN.matcher(block);
            if (availMatcher.find()) {
                availability = cleanText(availMatcher.group(1));
            }

            list.add(new Product(
                    nextId++,
                    name,
                    price,
                    currency,
                    rating,
                    ratingText,
                    availability,
                    category,
                    productUrl,
                    imageUrl
            ));
        }

        return list;
    }

    public static boolean isAllowedUrl(String url) {
        if (url == null) {
            return false;
        }
        try {
            URI uri = URI.create(url);
            return "https".equalsIgnoreCase(uri.getScheme())
                    && "books.toscrape.com".equalsIgnoreCase(uri.getHost());
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static String cleanText(String raw) {
        if (raw == null) {
            return "";
        }
        String withoutTags = TAG_PATTERN.matcher(raw).replaceAll(" ");
        return decodeEntities(withoutTags).replaceAll("\\s+", " ").trim();
    }

    static String decodeEntities(String input) {
        if (input == null || input.indexOf('&') == -1) {
            return input == null ? "" : input;
        }
        String result = input
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&apos;", "'")
                .replace("&nbsp;", " ")
                .replace("&pound;", "£");

        Matcher matcher = NUMERIC_ENTITY_PATTERN.matcher(result);
        StringBuilder sb = new StringBuilder();
        while (matcher.find()) {
            String code = matcher.group(1);
            try {
                int codePoint = code.startsWith("x") || code.startsWith("X")
                        ? Integer.parseInt(code.substring(1), 16)
                        : Integer.parseInt(code, 10);
                matcher.appendReplacement(sb, Matcher.quoteReplacement(new String(Character.toChars(codePoint))));
            } catch (IllegalArgumentException ignored) {
                matcher.appendReplacement(sb, Matcher.quoteReplacement(matcher.group(0)));
            }
        }
        matcher.appendTail(sb);
        return sb.toString();
    }
}
