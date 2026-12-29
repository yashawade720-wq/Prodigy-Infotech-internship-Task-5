(() => {
    "use strict";

    const state = {
        products: [],
        filtered: [],
        categoryName: "",
        pagesScraped: 0,
        durationMs: 0,
        csvPath: "output/products.csv",
        viewMode: "table"
    };

    const el = {
        scrapeForm: document.getElementById("scrapeForm"),
        categorySelect: document.getElementById("categorySelect"),
        maxPagesInput: document.getElementById("maxPagesInput"),
        scrapeBtn: document.getElementById("scrapeBtn"),
        scrapeBtnLabel: document.querySelector("#scrapeBtn .btn-label"),
        exportCsvBtn: document.getElementById("exportCsvBtn"),
        exportFilteredBtn: document.getElementById("exportFilteredBtn"),
        statusBar: document.getElementById("statusBar"),
        statCount: document.getElementById("statCount"),
        statCategory: document.getElementById("statCategory"),
        statAvgPrice: document.getElementById("statAvgPrice"),
        statPriceRange: document.getElementById("statPriceRange"),
        statAvgRating: document.getElementById("statAvgRating"),
        statTopRated: document.getElementById("statTopRated"),
        statCsvState: document.getElementById("statCsvState"),
        statCsvPath: document.getElementById("statCsvPath"),
        searchInput: document.getElementById("searchInput"),
        ratingFilter: document.getElementById("ratingFilter"),
        maxPriceFilter: document.getElementById("maxPriceFilter"),
        sortSelect: document.getElementById("sortSelect"),
        resetFiltersBtn: document.getElementById("resetFiltersBtn"),
        showingCount: document.getElementById("showingCount"),
        emptyState: document.getElementById("emptyState"),
        tableWrapper: document.getElementById("tableWrapper"),
        tableBody: document.getElementById("tableBody"),
        cardGrid: document.getElementById("cardGrid"),
        toggleButtons: document.querySelectorAll(".toggle-btn")
    };

    function safeUrl(raw) {
        try {
            const parsed = new URL(raw);
            if (parsed.protocol === "https:" || parsed.protocol === "http:") {
                return parsed.href;
            }
        } catch (_) {
            // Invalid URL
        }
        return "#";
    }

    function setStatus(message, type = "info") {
        if (!message) {
            el.statusBar.hidden = true;
            el.statusBar.textContent = "";
            el.statusBar.className = "status-bar";
            return;
        }
        el.statusBar.hidden = false;
        el.statusBar.textContent = message;
        el.statusBar.className = `status-bar ${type}`;
    }

    function setLoading(isLoading) {
        el.scrapeBtn.disabled = isLoading;
        el.scrapeBtn.classList.toggle("loading", isLoading);
        el.scrapeBtnLabel.textContent = isLoading ? "Scraping…" : "Scrape Products";
        el.categorySelect.disabled = isLoading;
        el.maxPagesInput.disabled = isLoading;
    }

    function createStarElement(rating, ratingText) {
        const wrapper = document.createElement("span");
        wrapper.className = "stars";
        wrapper.title = `${ratingText} (${rating} out of 5)`;

        const glyphs = document.createElement("span");
        glyphs.className = "star-glyphs";
        for (let i = 1; i <= 5; i++) {
            const star = document.createElement("span");
            star.className = i <= rating ? "star-on" : "star-off";
            star.textContent = "★";
            glyphs.appendChild(star);
        }

        const label = document.createElement("span");
        label.className = "rating-num";
        label.textContent = `${rating}/5`;

        wrapper.appendChild(glyphs);
        wrapper.appendChild(label);
        return wrapper;
    }

    function formatMoney(value, currency = "£") {
        return `${currency}${Number(value).toFixed(2)}`;
    }

    async function loadCategories() {
        try {
            const res = await fetch("/api/categories");
            if (!res.ok) return;
            const data = await res.json();
            if (!Array.isArray(data.categories) || data.categories.length === 0) return;

            const current = el.categorySelect.value;
            el.categorySelect.textContent = "";
            for (const cat of data.categories) {
                const option = document.createElement("option");
                option.value = cat.url;
                option.textContent = cat.name;
                el.categorySelect.appendChild(option);
            }
            if ([...el.categorySelect.options].some(o => o.value === current)) {
                el.categorySelect.value = current;
            }
        } catch (err) {
            console.warn("Could not fetch categories:", err);
        }
    }

    async function loadExistingProducts() {
        try {
            const res = await fetch("/api/products");
            if (!res.ok) return;
            const data = await res.json();
            if (data.csvPath) {
                state.csvPath = data.csvPath;
                el.statCsvPath.textContent = shortPath(data.csvPath);
                el.statCsvPath.title = data.csvPath;
            }
            if (Array.isArray(data.products) && data.products.length > 0) {
                applySnapshot(data, false);
                setStatus(
                    `Loaded ${data.products.length} previously scraped products from ${shortPath(state.csvPath)}.`,
                    "info"
                );
            }
        } catch (err) {
            console.warn("Could not load existing products:", err);
        }
    }

    function shortPath(fullPath) {
        if (!fullPath) return "output/products.csv";
        const normalized = fullPath.replace(/\\/g, "/");
        const idx = normalized.lastIndexOf("/output/");
        return idx >= 0 ? normalized.slice(idx + 1) : normalized;
    }

    function applySnapshot(data, isFresh) {
        state.products = Array.isArray(data.products) ? data.products : [];
        state.categoryName = data.categoryName || "All Books";
        state.pagesScraped = data.pagesScraped || 0;
        state.durationMs = data.durationMs || 0;
        if (data.csvPath) {
            state.csvPath = data.csvPath;
            el.statCsvPath.textContent = shortPath(data.csvPath);
            el.statCsvPath.title = data.csvPath;
        }
        el.exportCsvBtn.disabled = state.products.length === 0;
        el.statCsvState.textContent = state.products.length > 0 ? (isFresh ? "Updated" : "Ready") : "Pending";
        updateFiltersAndRender();
    }

    function hasActiveFilters() {
        return (
            el.searchInput.value.trim() !== "" ||
            Number(el.ratingFilter.value) > 0 ||
            el.maxPriceFilter.value.trim() !== "" ||
            el.sortSelect.value !== "default"
        );
    }

    function updateFiltersAndRender() {
        const query = el.searchInput.value.trim().toLowerCase();
        const minRating = Number(el.ratingFilter.value) || 0;
        const maxPriceRaw = el.maxPriceFilter.value.trim();
        const maxPrice = maxPriceRaw === "" ? Infinity : Number(maxPriceRaw);
        const sortBy = el.sortSelect.value;

        let list = state.products.filter(p => {
            if (query && !p.name.toLowerCase().includes(query) && !p.category.toLowerCase().includes(query)) {
                return false;
            }
            if (p.rating < minRating) {
                return false;
            }
            if (Number.isFinite(maxPrice) && p.price > maxPrice) {
                return false;
            }
            return true;
        });

        list = [...list];
        switch (sortBy) {
            case "price-asc":
                list.sort((a, b) => a.price - b.price);
                break;
            case "price-desc":
                list.sort((a, b) => b.price - a.price);
                break;
            case "rating-desc":
                list.sort((a, b) => b.rating - a.rating || a.price - b.price);
                break;
            case "name-asc":
                list.sort((a, b) => a.name.localeCompare(b.name));
                break;
            default:
                break;
        }

        state.filtered = list;
        updateStats();
        renderProducts();
    }

    function updateStats() {
        const items = state.filtered;
        el.statCount.textContent = items.length.toLocaleString();

        if (state.products.length === 0) {
            el.statCategory.textContent = "No scrape yet";
            el.statAvgPrice.textContent = "—";
            el.statPriceRange.textContent = "Range: —";
            el.statAvgRating.textContent = "—";
            el.statTopRated.textContent = "5-star items: 0";
            return;
        }

        const pageNote = state.pagesScraped > 0 ? ` • ${state.pagesScraped}p` : "";
        el.statCategory.textContent = `${state.categoryName}${pageNote}`;

        if (items.length === 0) {
            el.statAvgPrice.textContent = "—";
            el.statPriceRange.textContent = "No matching items";
            el.statAvgRating.textContent = "—";
            el.statTopRated.textContent = "5-star items: 0";
            return;
        }

        const currency = items[0].currency || "£";
        let sumPrice = 0;
        let minPrice = Infinity;
        let maxPrice = -Infinity;
        let sumRating = 0;
        let fiveStarCount = 0;

        for (const p of items) {
            sumPrice += p.price;
            if (p.price < minPrice) minPrice = p.price;
            if (p.price > maxPrice) maxPrice = p.price;
            sumRating += p.rating;
            if (p.rating === 5) fiveStarCount++;
        }

        el.statAvgPrice.textContent = formatMoney(sumPrice / items.length, currency);
        el.statPriceRange.textContent = `Range: ${formatMoney(minPrice, currency)} – ${formatMoney(maxPrice, currency)}`;
        el.statAvgRating.textContent = `${(sumRating / items.length).toFixed(2)} ★`;
        el.statTopRated.textContent = `5-star items: ${fiveStarCount}`;
    }

    function renderProducts() {
        const total = state.products.length;
        const shown = state.filtered.length;
        const activeFilter = hasActiveFilters();

        el.resetFiltersBtn.hidden = !activeFilter;
        el.exportFilteredBtn.hidden = !(total > 0 && shown > 0 && shown < total);
        el.exportFilteredBtn.textContent = `Export Filtered (${shown})`;

        el.showingCount.textContent = total === shown
            ? `Showing ${shown} product${shown === 1 ? "" : "s"}`
            : `Showing ${shown} of ${total} products`;

        if (shown === 0) {
            el.tableWrapper.hidden = true;
            el.cardGrid.hidden = true;
            el.emptyState.hidden = false;
            const heading = el.emptyState.querySelector("h2");
            const desc = el.emptyState.querySelector("p");
            if (total > 0) {
                heading.textContent = "No matching products";
                desc.textContent = "Try adjusting your search query, rating filter, or maximum price.";
            } else {
                heading.textContent = "No products loaded yet";
                desc.textContent = "Choose a category and number of pages above, then click Scrape Products to extract names, prices, and ratings directly into a CSV file.";
            }
            return;
        }

        el.emptyState.hidden = true;
        if (state.viewMode === "table") {
            el.tableWrapper.hidden = false;
            el.cardGrid.hidden = true;
            renderTable();
        } else {
            el.tableWrapper.hidden = true;
            el.cardGrid.hidden = false;
            renderCards();
        }
    }

    function renderTable() {
        const frag = document.createDocumentFragment();
        for (const p of state.filtered) {
            const tr = document.createElement("tr");

            const tdId = document.createElement("td");
            tdId.className = "col-id";
            tdId.textContent = String(p.id);
            tr.appendChild(tdId);

            const tdProduct = document.createElement("td");
            const wrap = document.createElement("div");
            wrap.className = "product-cell";
            if (p.imageUrl) {
                const img = document.createElement("img");
                img.className = "thumb";
                img.src = safeUrl(p.imageUrl);
                img.alt = p.name;
                img.loading = "lazy";
                wrap.appendChild(img);
            }
            const link = document.createElement("a");
            link.className = "product-link";
            link.href = safeUrl(p.productUrl);
            link.target = "_blank";
            link.rel = "noopener noreferrer";
            link.textContent = p.name;
            wrap.appendChild(link);
            tdProduct.appendChild(wrap);
            tr.appendChild(tdProduct);

            const tdCat = document.createElement("td");
            const catBadge = document.createElement("span");
            catBadge.className = "cat-badge";
            catBadge.textContent = p.category;
            tdCat.appendChild(catBadge);
            tr.appendChild(tdCat);

            const tdPrice = document.createElement("td");
            tdPrice.className = "col-num";
            const priceSpan = document.createElement("span");
            priceSpan.className = "price-tag";
            priceSpan.textContent = p.formattedPrice || formatMoney(p.price, p.currency);
            tdPrice.appendChild(priceSpan);
            tr.appendChild(tdPrice);

            const tdRating = document.createElement("td");
            tdRating.appendChild(createStarElement(p.rating, p.ratingText));
            tr.appendChild(tdRating);

            const tdAvail = document.createElement("td");
            const availBadge = document.createElement("span");
            const inStock = p.availability.toLowerCase().includes("in stock");
            availBadge.className = inStock ? "avail-badge" : "avail-badge other";
            availBadge.textContent = p.availability;
            tdAvail.appendChild(availBadge);
            tr.appendChild(tdAvail);

            frag.appendChild(tr);
        }
        el.tableBody.textContent = "";
        el.tableBody.appendChild(frag);
    }

    function renderCards() {
        const frag = document.createDocumentFragment();
        for (const p of state.filtered) {
            const card = document.createElement("article");
            card.className = "product-card";

            const media = document.createElement("div");
            media.className = "card-media";
            if (p.imageUrl) {
                const img = document.createElement("img");
                img.src = safeUrl(p.imageUrl);
                img.alt = p.name;
                img.loading = "lazy";
                media.appendChild(img);
            }
            card.appendChild(media);

            const body = document.createElement("div");
            body.className = "card-body";

            const title = document.createElement("h3");
            title.className = "card-title";
            title.title = p.name;
            const link = document.createElement("a");
            link.href = safeUrl(p.productUrl);
            link.target = "_blank";
            link.rel = "noopener noreferrer";
            link.textContent = p.name;
            title.appendChild(link);
            body.appendChild(title);

            body.appendChild(createStarElement(p.rating, p.ratingText));

            const footer = document.createElement("div");
            footer.className = "card-footer";
            const price = document.createElement("span");
            price.className = "card-price";
            price.textContent = p.formattedPrice || formatMoney(p.price, p.currency);
            footer.appendChild(price);

            const avail = document.createElement("span");
            avail.className = p.availability.toLowerCase().includes("in stock") ? "avail-badge" : "avail-badge other";
            avail.textContent = p.availability;
            footer.appendChild(avail);

            body.appendChild(footer);
            card.appendChild(body);
            frag.appendChild(card);
        }
        el.cardGrid.textContent = "";
        el.cardGrid.appendChild(frag);
    }

    function csvEscape(value) {
        const str = value == null ? "" : String(value);
        if (/[",\r\n]/.test(str)) {
            return `"${str.replace(/"/g, '""')}"`;
        }
        return str;
    }

    function downloadFilteredCsv() {
        const header = "ID,Name,Price,Currency,Rating,Rating Text,Availability,Category,Product URL,Image URL";
        const rows = state.filtered.map(p => [
            p.id,
            csvEscape(p.name),
            Number(p.price).toFixed(2),
            csvEscape(p.currency),
            p.rating,
            csvEscape(p.ratingText),
            csvEscape(p.availability),
            csvEscape(p.category),
            csvEscape(p.productUrl),
            csvEscape(p.imageUrl)
        ].join(","));
        const content = "\uFEFF" + [header, ...rows].join("\r\n") + "\r\n";
        const blob = new Blob([content], { type: "text/csv;charset=utf-8;" });
        const url = URL.createObjectURL(blob);
        const a = document.createElement("a");
        a.href = url;
        a.download = "products_filtered.csv";
        document.body.appendChild(a);
        a.click();
        a.remove();
        URL.revokeObjectURL(url);
    }

    async function handleScrapeSubmit(event) {
        event.preventDefault();
        const selectedOption = el.categorySelect.options[el.categorySelect.selectedIndex];
        const categoryUrl = el.categorySelect.value;
        const categoryName = selectedOption ? selectedOption.textContent : "All Books";
        const maxPages = Math.min(50, Math.max(1, parseInt(el.maxPagesInput.value, 10) || 1));
        el.maxPagesInput.value = String(maxPages);

        setLoading(true);
        setStatus(`Scraping "${categoryName}" (up to ${maxPages} page${maxPages === 1 ? "" : "s"}) from books.toscrape.com…`, "info");

        try {
            const params = new URLSearchParams({
                url: categoryUrl,
                category: categoryName,
                maxPages: String(maxPages)
            });
            const res = await fetch(`/api/scrape?${params.toString()}`, { method: "POST" });
            const data = await res.json();
            if (!res.ok) {
                throw new Error(data.error || `Server error (${res.status})`);
            }
            applySnapshot(data, true);
            const secs = (data.durationMs / 1000).toFixed(2);
            setStatus(
                `Scraped ${data.count} product${data.count === 1 ? "" : "s"} across ${data.pagesScraped} page${data.pagesScraped === 1 ? "" : "s"} in ${secs}s. Saved to ${shortPath(data.csvPath)}.`,
                "success"
            );
        } catch (err) {
            setStatus(`Scraping failed: ${err.message}`, "error");
        } finally {
            setLoading(false);
        }
    }

    function wireEvents() {
        el.scrapeForm.addEventListener("submit", handleScrapeSubmit);

        el.exportCsvBtn.addEventListener("click", () => {
            window.location.href = "/api/export/csv";
        });

        el.exportFilteredBtn.addEventListener("click", downloadFilteredCsv);

        el.searchInput.addEventListener("input", updateFiltersAndRender);
        el.ratingFilter.addEventListener("change", updateFiltersAndRender);
        el.maxPriceFilter.addEventListener("input", updateFiltersAndRender);
        el.sortSelect.addEventListener("change", updateFiltersAndRender);

        el.resetFiltersBtn.addEventListener("click", () => {
            el.searchInput.value = "";
            el.ratingFilter.value = "0";
            el.maxPriceFilter.value = "";
            el.sortSelect.value = "default";
            updateFiltersAndRender();
        });

        for (const btn of el.toggleButtons) {
            btn.addEventListener("click", () => {
                state.viewMode = btn.dataset.view;
                for (const b of el.toggleButtons) {
                    const active = b === btn;
                    b.classList.toggle("active", active);
                    b.setAttribute("aria-pressed", String(active));
                }
                renderProducts();
            });
        }
    }

    wireEvents();
    loadCategories();
    loadExistingProducts();
})();
