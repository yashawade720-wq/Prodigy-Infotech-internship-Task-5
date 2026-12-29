# E-Commerce Product Scraper (HTML, CSS, JavaScript & Java)

A zero-dependency web application that scrapes product information (**names**, **prices**, **ratings**, **availability**, **category**, **URLs**, and **cover images**) from [Books to Scrape](https://books.toscrape.com/) — a public sandbox e-commerce website built for practicing web scraping — and saves the results to a structured CSV file (`output/products.csv`).

## Project Structure

```text
├── src/com/scraper/
│   ├── Main.java          # Built-in HTTP server (port 8080) & CLI entry point
│   ├── BookScraper.java   # Java HttpClient scraper (pagination, categories, HTML parsing)
│   ├── Product.java       # Product data record
│   ├── CsvWriter.java     # RFC 4180 UTF-8 CSV writer/reader (with BOM for Excel)
│   └── JsonUtil.java      # Dependency-free JSON serializer
├── web/
│   ├── index.html         # Dashboard markup
│   ├── styles.css         # Responsive styling
│   └── app.js             # API calls, live filtering, sorting, view toggle & CSV export
├── output/
│   └── products.csv       # Automatically generated CSV export
└── run.bat                # One-click compile & start script (Windows)
```

## How to Run

### Option 1: Web Dashboard (Recommended)
Run `run.bat`, or compile and launch manually with Java:

```powershell
mkdir out -Force
javac -encoding UTF-8 -d out src\com\scraper\*.java
java -cp out com.scraper.Main
```

Then open **http://localhost:8080** in your browser.

1. Pick a **Category** (fetched live from `books.toscrape.com`) and **Max Pages** (1–50).
2. Click **Scrape Products** to extract data and automatically write `output/products.csv`.
3. Search, filter by star rating or max price, sort, switch between Table and Card Grid views, and click **Export CSV** (or **Export Filtered**).

### Option 2: CLI Mode (Headless)
Scrape directly from the terminal without starting the web server:

```powershell
java -cp out com.scraper.Main --cli --pages 3
```

Optional flags: `--pages <n>`, `--url <category-url>`, `--category "<name>"`, `--port <port>` (web mode).

## API Endpoints

| Method | Endpoint | Description |
|--------|----------|-------------|
| `GET` | `/api/categories` | Fetches live product categories from `books.toscrape.com` |
| `POST` | `/api/scrape?url=...&category=...&maxPages=2` | Scrapes products, writes `output/products.csv`, and returns JSON |
| `GET` | `/api/products` | Returns the latest scraped products |
| `GET` | `/api/export/csv` | Downloads `products.csv` (UTF-8 with BOM) |
