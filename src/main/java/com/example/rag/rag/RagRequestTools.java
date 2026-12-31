package com.example.rag.rag;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.example.rag.model.OrderEntity;
import com.example.rag.service.OrderService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.util.StringUtils;

import com.example.rag.web.WebResearchPipeline;
import com.example.rag.web.WebSource;

public final class RagRequestTools {

    private static final Logger log = LoggerFactory.getLogger(RagRequestTools.class);

    static final int MAX_TOOL_CALLS = 5;

    private static final String LIMIT_REACHED = "Tool limit reached. Answer with what you have.";

    private static final int MAX_LINKS = 2;

    private static final int MIN_PAGE_CHARACTERS = 200;

    private static final int MAX_DOCUMENT_CHARACTERS = 20_000;

    private final Function<String, List<Document>> vectorSearch;

    private final WebResearchPipeline webPipeline;

    private final boolean webAllowed;

    private final List<String> attachments;

    private final Function<List<String>, List<Document>> attachmentLoader;

    private final Function<List<String>, List<Document>> wholeDocumentFinder;

    private final Function<List<Document>, String> transactionCsvExporter;

    private final List<Document> collectedDocs = Collections.synchronizedList(new ArrayList<>());

    private final List<WebSource> collectedWeb = Collections.synchronizedList(new ArrayList<>());

    private final AtomicInteger pagesRead = new AtomicInteger();

    private final AtomicInteger toolCalls = new AtomicInteger();

    private final AtomicBoolean orderToolUsed = new AtomicBoolean();

    private final String traceId = java.util.UUID.randomUUID().toString().substring(0, 8);

    private final OrderService orderService;
    public RagRequestTools(
            Function<String, List<Document>> vectorSearch,
            WebResearchPipeline webPipeline,
            boolean webAllowed,
            List<String> attachments,
            Function<List<String>, List<Document>> attachmentLoader,
            Function<List<String>, List<Document>> wholeDocumentFinder,
            Function<List<Document>, String> transactionCsvExporter, OrderService orderService) {
        this.vectorSearch = vectorSearch;
        this.webPipeline = webPipeline;
        this.webAllowed = webAllowed;
        this.attachments = attachments == null ? List.of() : List.copyOf(attachments);
        this.attachmentLoader = attachmentLoader;
        this.wholeDocumentFinder = wholeDocumentFinder;
        this.transactionCsvExporter = transactionCsvExporter;
        this.orderService = orderService;
    }

    @Tool(description = "Search uploaded local documents using semantic similarity. Call this before searching the web.")
    public String searchDocuments(
            @ToolParam(description = "Search query describing the information needed") String query) {
        checkCancelled();
        if (overBudget()) {
            return LIMIT_REACHED;
        }
        long startNanos = System.nanoTime();
        if (!StringUtils.hasText(query)) {
            log.info("[{}] tool=searchDocuments query=<blank> hits=0 ms={}", this.traceId, elapsedMs(startNanos));
            return "No query provided.";
        }
        List<Document> matches = this.vectorSearch.apply(query);
        int hits = matches == null ? 0 : matches.size();
        if (hits == 0) {
            log.info("[{}] tool=searchDocuments query=\"{}\" hits=0 ms={}", this.traceId, query, elapsedMs(startNanos));
            return "No matching local document passages found.";
        }
        this.collectedDocs.addAll(matches);
        log.info("[{}] tool=searchDocuments query=\"{}\" hits={} sources={} ms={}",
                this.traceId,
                query,
                hits,
                matches.stream().map(RagRequestTools::sourceName).distinct().toList(),
                elapsedMs(startNanos));
        return matches.stream()
                .map(doc -> "[" + sourceName(doc) + "]\n" + Objects.requireNonNullElse(doc.getText(), ""))
                .collect(Collectors.joining("\n\n"));
    }

    @Tool(description = "Run live web research when local documents do not answer a current or external question.")
    public String researchWeb(
            @ToolParam(description = "Web search query") String query) {
        checkCancelled();
        if (overBudget()) {
            return LIMIT_REACHED;
        }
        long startNanos = System.nanoTime();
        if (!this.webAllowed || this.webPipeline == null) {
            log.info("[{}] tool=researchWeb query=\"{}\" skipped=webDisabled ms={}",
                    this.traceId, query, elapsedMs(startNanos));
            return "Web access is disabled for this request.";
        }
        WebResearchPipeline.WebResearchResult result = this.webPipeline.research(query);
        int hits = result == null ? 0 : result.sources().size();
        if (hits == 0) {
            log.info("[{}] tool=researchWeb query=\"{}\" hits=0 ms={}", this.traceId, query, elapsedMs(startNanos));
            return "Live web research returned no results.";
        }
        this.collectedWeb.addAll(result.sources());
        log.info("[{}] tool=researchWeb query=\"{}\" hits={} ms={}", this.traceId, query, hits, elapsedMs(startNanos));
        return result.sources().stream()
                .map(src -> "[" + src.name() + " | " + src.url() + "]\n" + Objects.requireNonNullElse(src.excerpt(), ""))
                .collect(Collectors.joining("\n\n"));
    }

    @Tool(description = "Read the text of a specific http or https URL given by the user (up to 2 URLs per turn).")
    public String readWebPage(
            @ToolParam(description = "Full http or https URL from the user message") String url) {
        checkCancelled();
        if (overBudget()) {
            return LIMIT_REACHED;
        }
        long startNanos = System.nanoTime();
        if (!this.webAllowed || this.webPipeline == null) {
            log.info("[{}] tool=readWebPage url=\"{}\" skipped=webDisabled ms={}",
                    this.traceId, url, elapsedMs(startNanos));
            return "Web access is off, so the link could not be read.";
        }
        if (!StringUtils.hasText(url) || !url.toLowerCase(Locale.ROOT).matches("^https?://.*")) {
            log.info("[{}] tool=readWebPage url=\"{}\" skipped=invalidUrl ms={}",
                    this.traceId, url, elapsedMs(startNanos));
            return "Invalid URL: must start with http:// or https://.";
        }
        if (this.pagesRead.incrementAndGet() > MAX_LINKS) {
            log.info("[{}] tool=readWebPage url=\"{}\" skipped=maxLinks ms={}",
                    this.traceId, url, elapsedMs(startNanos));
            return "Skipped " + url + ": maximum of " + MAX_LINKS + " linked pages reached for this turn.";
        }
        try {
            var page = this.webPipeline.readPage(url);
            int chars = page.text().length();
            if (chars < MIN_PAGE_CHARACTERS) {
                log.info("[{}] tool=readWebPage url=\"{}\" chars={} status=tooShort ms={}",
                        this.traceId, url, chars, elapsedMs(startNanos));
                return "Could not read " + url + ": page returned fewer than " + MIN_PAGE_CHARACTERS
                        + " characters (may block automated requests or require JavaScript).";
            }
            String title = StringUtils.hasText(page.title()) ? page.title() : page.url();
            this.collectedWeb.add(new WebSource(title, page.text(), page.url()));
            log.info("[{}] tool=readWebPage url=\"{}\" chars={} status=ok ms={}",
                    this.traceId, url, chars, elapsedMs(startNanos));
            return "[" + page.url() + "]\n" + page.text();
        }
        catch (RuntimeException ex) {
            checkCancelled();
            log.warn("[{}] tool=readWebPage url=\"{}\" status=error ms={} reason={}",
                    this.traceId, url, elapsedMs(startNanos), ex.getMessage());
            return "Could not read " + url + ": " + ex.getMessage();
        }
    }

    @Tool(description = "Read files attached to this request or project metadata files (such as this-project.txt).")
    public String readAttachedFiles(
            @ToolParam(description = "Optional filenames to read; leave empty to read the request's attached files")
            List<String> fileNames) {
        checkCancelled();
        if (overBudget()) {
            return LIMIT_REACHED;
        }
        long startNanos = System.nanoTime();
        List<String> targets = (fileNames != null && !fileNames.isEmpty()) ? fileNames : this.attachments;
        if (targets.isEmpty()) {
            log.info("[{}] tool=readAttachedFiles targets=[] loaded=0 ms={}", this.traceId, elapsedMs(startNanos));
            return "No files are attached to this request.";
        }
        List<Document> loaded = limit(this.attachmentLoader.apply(targets));
        log.info("[{}] tool=readAttachedFiles targets={} loaded={} ms={}",
                this.traceId, targets, loaded.size(), elapsedMs(startNanos));
        if (loaded.isEmpty()) {
            return "No readable content found for: " + String.join(", ", targets);
        }
        this.collectedDocs.addAll(loaded);
        return loaded.stream()
                .map(doc -> "[" + sourceName(doc) + "]\n" + Objects.requireNonNullElse(doc.getText(), ""))
                .collect(Collectors.joining("\n\n"));
    }

    @Tool(description = "Find complete stored files matching all given keywords and export bank/card transactions as CSV.",
            returnDirect = true)
    public String exportTransactionsCsv(
            @ToolParam(description = "Distinctive words identifying the stored file (exclude generic words like csv or invoice)")
            List<String> keywords) {
        checkCancelled();
        if (overBudget()) {
            return "I hit the tool limit before I could build the spreadsheet. Please ask again.";
        }
        long startNanos = System.nanoTime();
        List<String> clean = keywords == null ? List.of() : keywords.stream()
                .filter(StringUtils::hasText)
                .map(w -> w.toLowerCase(Locale.ROOT).trim())
                .distinct()
                .toList();
        if (clean.isEmpty()) {
            log.info("[{}] tool=exportTransactionsCsv keywords=[] files=0 ms={}", this.traceId, elapsedMs(startNanos));
            return "Provide at least one distinctive keyword to locate the stored file.";
        }
        List<Document> matched = this.wholeDocumentFinder.apply(clean);
        int fileCount = matched == null ? 0 : matched.size();
        if (fileCount == 0) {
            log.info("[{}] tool=exportTransactionsCsv keywords={} files=0 ms={}",
                    this.traceId, clean, elapsedMs(startNanos));
            return "I couldn't find a stored file that mentions all of these: "
                    + String.join(" / ", clean)
                    + ". Upload the file, or ask using words that appear in it.";
        }
        this.collectedDocs.addAll(matched);
        String csv = this.transactionCsvExporter.apply(matched);
        boolean exported = StringUtils.hasText(csv);
        log.info("[{}] tool=exportTransactionsCsv keywords={} files={} mode={} ms={}",
                this.traceId, clean, fileCount, exported ? "csv" : "fallbackText", elapsedMs(startNanos));
        if (exported) {
            return csv;
        }
        return limit(matched).stream()
                .map(doc -> "[" + sourceName(doc) + "]\n" + Objects.requireNonNullElse(doc.getText(), ""))
                .collect(Collectors.joining("\n\n"));
    }

    @Tool(description = "Look up real order details so you can answer the customer's order-status question in natural language.")
    public String getOrderStatus(String orderId) {
        OrderEntity order = this.orderService.getOrderStatus(orderId);
        this.orderToolUsed.set(true);
        return orderDetails("Order status", order);
    }

    @Tool(description = "Look up all orders with the given payment status and return their details.")
    public String getOrdersByPaymentStatus(
            @ToolParam(description = "Payment status to match, such as PAID, PENDING, or REFUNDED") String paymentStatus) {
        List<OrderEntity> orders = this.orderService.getOrdersByPaymentStatus(paymentStatus);
        this.orderToolUsed.set(true);
        if (orders.isEmpty()) {
            return "No orders found with payment status: " + paymentStatus;
        }
        return "Orders found: " + orders.size() + "\n\n"
                + orders.stream()
                        .map(order -> orderDetails("Order", order))
                        .collect(Collectors.joining("\n\n"));
    }

    @Tool(description = "Cancel an order and use the returned order details to explain the result to the customer in natural language.")
    public String cancelOrder(String orderId) {
        OrderEntity order = this.orderService.cancelOrder(orderId);
        this.orderToolUsed.set(true);
        return orderDetails("Order cancelled", order);
    }

    public boolean orderToolUsed() {
        return this.orderToolUsed.get();
    }

    private boolean overBudget() {
        if (this.toolCalls.incrementAndGet() <= MAX_TOOL_CALLS) {
            return false;
        }
        log.info("[{}] tool call skipped=limit max={}", this.traceId, MAX_TOOL_CALLS);
        return true;
    }

    private static long elapsedMs(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000L;
    }

    public List<Document> collectedDocuments() {
        synchronized (this.collectedDocs) {
            return List.copyOf(this.collectedDocs);
        }
    }

    public List<WebSource> collectedWebSources() {
        synchronized (this.collectedWeb) {
            return List.copyOf(this.collectedWeb);
        }
    }

    private static void checkCancelled() {
        if (Thread.currentThread().isInterrupted()) {
            throw new CancellationException("Question cancelled");
        }
    }

    private static String sourceName(Document document) {
        Object source = document.getMetadata().get("source");
        return source == null ? String.valueOf(document.getId()) : String.valueOf(source);
    }

    private static String orderDetails(String heading, OrderEntity order) {
        return """
                %s
                Order ID: %s
                Customer: %s
                Product: %s
                Status: %s
                Current location: %s
                Expected delivery: %s
                Total amount: %s
                Payment status: %s
                """.formatted(
                heading,
                display(order.getOrderId()),
                display(order.getCustomerName()),
                display(order.getProductName()),
                display(order.getStatus()),
                display(order.getCurrentLocation()),
                display(order.getExpectedDelivery()),
                display(order.getTotalAmount()),
                display(order.getPaymentStatus())).strip();
    }

    private static String display(Object value) {
        return Objects.toString(value, "Not available");
    }

    private static List<Document> limit(List<Document> documents) {
        List<Document> limited = new ArrayList<>();
        int remaining = MAX_DOCUMENT_CHARACTERS;
        for (Document document : documents) {
            if (remaining <= 0) {
                break;
            }
            String raw = Objects.requireNonNullElse(document.getText(), "");
            String text = raw.substring(0, Math.min(raw.length(), remaining));
            remaining -= text.length();
            limited.add(Document.builder()
                    .text(text)
                    .metadata(document.getMetadata())
                    .score(document.getScore())
                    .build());
        }
        return limited;
    }
    public String traceId() {
        return this.traceId;
    }

    public int toolCallCount() {
        return this.toolCalls.get();
    }

}
