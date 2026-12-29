package com.scraper;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Entry point for the Java Product Scraper application.
 *
 * Modes:
 *   - Default (Web App): starts an HTTP server on http://localhost:8080 serving
 *     the HTML/CSS/JS frontend and JSON/CSV scraping APIs.
 *   - CLI (--cli): scrapes directly from the terminal and writes output/products.csv.
 */
public class Main {

    private static final int DEFAULT_PORT = 8080;
    private static final Path WEB_DIR = Paths.get("web").toAbsolutePath().normalize();
    private static final Path CSV_OUTPUT_PATH = Paths.get("output", "products.csv").toAbsolutePath().normalize();

    private static final BookScraper SCRAPER = new BookScraper();
    private static final AtomicReference<Snapshot> LATEST_SNAPSHOT = new AtomicReference<>();

    private record Snapshot(
            List<Product> products,
            String categoryName,
            int pagesScraped,
            long durationMs,
            String scrapedAt
    ) {
    }

    public static void main(String[] args) throws Exception {
        if (hasFlag(args, "--cli")) {
            runCli(args);
            return;
        }
        int port = parseIntArg(args, "--port", DEFAULT_PORT);
        loadExistingCsvIfPresent();
        startServer(port);
    }

    private static void runCli(String[] args) throws Exception {
        int maxPages = parseIntArg(args, "--pages", 2);
        String categoryUrl = getArgValue(args, "--url", BookScraper.DEFAULT_CATEGORY_URL);
        String categoryName = getArgValue(args, "--category", BookScraper.DEFAULT_CATEGORY_NAME);

        System.out.println("Scraping " + categoryName + " (" + maxPages + " page(s)) from " + categoryUrl + "...");
        BookScraper.ScrapeResult result = SCRAPER.scrape(categoryUrl, categoryName, maxPages);
        CsvWriter.writeToFile(result.products(), CSV_OUTPUT_PATH);

        System.out.printf(Locale.US,
                "Done! Extracted %d products across %d page(s) in %d ms.%nSaved CSV to: %s%n",
                result.products().size(),
                result.pagesScraped(),
                result.durationMs(),
                CSV_OUTPUT_PATH
        );
    }

    private static void loadExistingCsvIfPresent() {
        try {
            if (Files.exists(CSV_OUTPUT_PATH)) {
                List<Product> existing = CsvWriter.readFromFile(CSV_OUTPUT_PATH);
                if (!existing.isEmpty()) {
                    String cat = existing.get(0).category();
                    String modified = Files.getLastModifiedTime(CSV_OUTPUT_PATH).toInstant().toString();
                    LATEST_SNAPSHOT.set(new Snapshot(existing, cat, 0, 0, modified));
                    System.out.println("Loaded " + existing.size() + " existing product(s) from " + CSV_OUTPUT_PATH);
                }
            }
        } catch (IOException e) {
            System.err.println("Note: could not load previous CSV: " + e.getMessage());
        }
    }

    private static void startServer(int port) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());

        server.createContext("/api/categories", Main::handleCategories);
        server.createContext("/api/scrape", Main::handleScrape);
        server.createContext("/api/products", Main::handleProducts);
        server.createContext("/api/export/csv", Main::handleExportCsv);
        server.createContext("/", Main::handleStatic);

        server.start();
        System.out.println("===================================================");
        System.out.println("  Java E-Commerce Product Scraper is running!");
        System.out.println("  Open: http://localhost:" + port);
        System.out.println("  CSV Output: " + CSV_OUTPUT_PATH);
        System.out.println("  Press Ctrl+C to stop.");
        System.out.println("===================================================");
    }

    private static void handleCategories(HttpExchange exchange) throws IOException {
        if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
            sendJson(exchange, 405, "{\"error\":\"Method not allowed\"}");
            return;
        }
        try {
            List<BookScraper.Category> categories = SCRAPER.fetchCategories();
            sendJson(exchange, 200, "{\"categories\":" + JsonUtil.categoriesToJsonArray(categories) + "}");
        } catch (Exception e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            String fallback = "[{\"name\":" + JsonUtil.quote(BookScraper.DEFAULT_CATEGORY_NAME)
                    + ",\"url\":" + JsonUtil.quote(BookScraper.DEFAULT_CATEGORY_URL) + "}]";
            sendJson(exchange, 200, "{\"categories\":" + fallback
                    + ",\"warning\":" + JsonUtil.quote("Could not refresh categories: " + e.getMessage()) + "}");
        }
    }

    private static void handleScrape(HttpExchange exchange) throws IOException {
        String method = exchange.getRequestMethod().toUpperCase(Locale.ROOT);
        if (!"POST".equals(method) && !"GET".equals(method)) {
            sendJson(exchange, 405, "{\"error\":\"Method not allowed\"}");
            return;
        }
        Map<String, String> params = parseQuery(exchange.getRequestURI().getRawQuery());
        String categoryUrl = params.getOrDefault("url", BookScraper.DEFAULT_CATEGORY_URL);
        String categoryName = params.getOrDefault("category", BookScraper.DEFAULT_CATEGORY_NAME);
        int maxPages = 2;
        try {
            if (params.containsKey("maxPages")) {
                maxPages = Integer.parseInt(params.get("maxPages"));
            }
        } catch (NumberFormatException ignored) {
            sendJson(exchange, 400, "{\"error\":\"Invalid maxPages value\"}");
            return;
        }

        if (!BookScraper.isAllowedUrl(categoryUrl)) {
            sendJson(exchange, 400, "{\"error\":\"Only https://books.toscrape.com/ URLs are allowed.\"}");
            return;
        }

        try {
            BookScraper.ScrapeResult result = SCRAPER.scrape(categoryUrl, categoryName, maxPages);
            CsvWriter.writeToFile(result.products(), CSV_OUTPUT_PATH);

            Snapshot snapshot = new Snapshot(
                    result.products(),
                    result.categoryName(),
                    result.pagesScraped(),
                    result.durationMs(),
                    Instant.now().toString()
            );
            LATEST_SNAPSHOT.set(snapshot);
            sendJson(exchange, 200, buildSnapshotJson(snapshot));
        } catch (IllegalArgumentException e) {
            sendJson(exchange, 400, "{\"error\":" + JsonUtil.quote(e.getMessage()) + "}");
        } catch (Exception e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            sendJson(exchange, 502, "{\"error\":" + JsonUtil.quote("Scraping failed: " + e.getMessage()) + "}");
        }
    }

    private static void handleProducts(HttpExchange exchange) throws IOException {
        if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
            sendJson(exchange, 405, "{\"error\":\"Method not allowed\"}");
            return;
        }
        Snapshot snapshot = LATEST_SNAPSHOT.get();
        if (snapshot == null) {
            sendJson(exchange, 200, "{\"products\":[],\"categoryName\":\"\",\"pagesScraped\":0,\"durationMs\":0,\"scrapedAt\":null,\"csvPath\":"
                    + JsonUtil.quote(CSV_OUTPUT_PATH.toString()) + "}");
            return;
        }
        sendJson(exchange, 200, buildSnapshotJson(snapshot));
    }

    private static void handleExportCsv(HttpExchange exchange) throws IOException {
        if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
            sendJson(exchange, 405, "{\"error\":\"Method not allowed\"}");
            return;
        }
        byte[] bytes;
        Snapshot snapshot = LATEST_SNAPSHOT.get();
        if (snapshot != null && !snapshot.products().isEmpty()) {
            bytes = CsvWriter.toCsv(snapshot.products()).getBytes(StandardCharsets.UTF_8);
        } else if (Files.exists(CSV_OUTPUT_PATH)) {
            bytes = Files.readAllBytes(CSV_OUTPUT_PATH);
        } else {
            sendJson(exchange, 404, "{\"error\":\"No scraped data available yet. Run a scrape first.\"}");
            return;
        }

        exchange.getResponseHeaders().set("Content-Type", "text/csv; charset=utf-8");
        exchange.getResponseHeaders().set("Content-Disposition", "attachment; filename=\"products.csv\"");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(200, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }

    private static void handleStatic(HttpExchange exchange) throws IOException {
        if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())
                && !"HEAD".equalsIgnoreCase(exchange.getRequestMethod())) {
            sendText(exchange, 405, "text/plain; charset=utf-8", "Method Not Allowed");
            return;
        }
        String rawPath = exchange.getRequestURI().getPath();
        if (rawPath == null || rawPath.isEmpty() || "/".equals(rawPath)) {
            rawPath = "/index.html";
        }
        String relative = rawPath.startsWith("/") ? rawPath.substring(1) : rawPath;
        Path target = WEB_DIR.resolve(relative).normalize();

        if (!target.startsWith(WEB_DIR) || !Files.exists(target) || Files.isDirectory(target)) {
            sendText(exchange, 404, "text/plain; charset=utf-8", "404 Not Found");
            return;
        }

        byte[] content = Files.readAllBytes(target);
        exchange.getResponseHeaders().set("Content-Type", detectContentType(target));
        exchange.getResponseHeaders().set("Cache-Control", "no-cache");
        if ("HEAD".equalsIgnoreCase(exchange.getRequestMethod())) {
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
            return;
        }
        exchange.sendResponseHeaders(200, content.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(content);
        }
    }

    private static String buildSnapshotJson(Snapshot s) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("products", JsonUtil.productsToJsonArray(s.products()));
        fields.put("count", String.valueOf(s.products().size()));
        fields.put("categoryName", JsonUtil.quote(s.categoryName()));
        fields.put("pagesScraped", String.valueOf(s.pagesScraped()));
        fields.put("durationMs", String.valueOf(s.durationMs()));
        fields.put("scrapedAt", JsonUtil.quote(s.scrapedAt()));
        fields.put("csvPath", JsonUtil.quote(CSV_OUTPUT_PATH.toString()));
        return JsonUtil.objectOf(fields);
    }

    private static void sendJson(HttpExchange exchange, int status, String json) throws IOException {
        sendText(exchange, status, "application/json; charset=utf-8", json);
    }

    private static void sendText(HttpExchange exchange, int status, String contentType, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", contentType);
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }

    private static String detectContentType(Path path) {
        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
        if (name.endsWith(".html")) return "text/html; charset=utf-8";
        if (name.endsWith(".css")) return "text/css; charset=utf-8";
        if (name.endsWith(".js")) return "application/javascript; charset=utf-8";
        if (name.endsWith(".json")) return "application/json; charset=utf-8";
        if (name.endsWith(".svg")) return "image/svg+xml";
        if (name.endsWith(".png")) return "image/png";
        if (name.endsWith(".jpg") || name.endsWith(".jpeg")) return "image/jpeg";
        if (name.endsWith(".ico")) return "image/x-icon";
        return "application/octet-stream";
    }

    private static Map<String, String> parseQuery(String query) {
        Map<String, String> map = new HashMap<>();
        if (query == null || query.isEmpty()) {
            return map;
        }
        for (String pair : query.split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0) {
                String k = URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8);
                String v = URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8);
                map.put(k, v);
            }
        }
        return map;
    }

    private static boolean hasFlag(String[] args, String flag) {
        for (String arg : args) {
            if (flag.equalsIgnoreCase(arg)) {
                return true;
            }
        }
        return false;
    }

    private static int parseIntArg(String[] args, String key, int defaultValue) {
        String value = getArgValue(args, key, null);
        if (value == null) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException ignored) {
            return defaultValue;
        }
    }

    private static String getArgValue(String[] args, String key, String defaultValue) {
        for (int i = 0; i < args.length - 1; i++) {
            if (key.equalsIgnoreCase(args[i])) {
                return args[i + 1];
            }
        }
        return defaultValue;
    }
}
