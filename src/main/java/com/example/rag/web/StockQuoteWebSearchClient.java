package com.example.rag.web;

import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Resolves a stock/company name from a price question and fetches the live quote
 * from CNBC's public REST API. Symbol resolution tries the question itself, Yahoo's
 * symbol search API, and tickers mentioned in Google News headlines. No API key or
 * URL is supplied by the caller; results flow into the LangChain4j web pipeline.
 */
public class StockQuoteWebSearchClient implements WebSearchClient {

	private static final Logger logger = LoggerFactory.getLogger(StockQuoteWebSearchClient.class);

	private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

	private static final Pattern PRICE_INTENT = Pattern.compile(
			"(?i)(stock|share|equity|ticker).{0,40}(price|quote|value|worth)"
					+ "|(price|quote|value).{0,40}(stock|share|ticker)"
					+ "|\\b(price|quote)\\s+of\\s+[\\w.& -]+");

	private static final Pattern NOISE_WORDS = Pattern.compile(
			"(?i)\\b(what|whats|is|are|was|were|the|a|an|of|for|in|on|to|at|by|with|does|do|did|has|have|"
					+ "how|much|many|current|currently|latest|today|now|recent|recently|stock|stocks|share|shares|"
					+ "price|quote|value|worth|company|corporation|inc|tell|me|please|can|you|give|show|find|"
					+ "about|it|its|that|this|and|or)\\b");

	private static final Pattern TICKER_IN_TEXT = Pattern.compile("(?:\\$|\\()([A-Z]{1,5})(?:\\)|:NYSE|:NASDAQ|\\b)");

	private static final String USER_AGENT = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) "
			+ "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

	private final RestClient restClient;

	private final WebSearchProperties properties;

	private final GoogleNewsRssWebSearchClient newsClient;

	public StockQuoteWebSearchClient(RestClient restClient, WebSearchProperties properties) {
		this.restClient = restClient;
		this.properties = properties;
		this.newsClient = new GoogleNewsRssWebSearchClient(restClient, properties);
	}

	@Override
	public String providerName() {
		return "stock-quote";
	}

	@Override
	public List<WebResult> search(String query, int maxResults) {
		if (!PRICE_INTENT.matcher(query).find()) {
			return List.of();
		}
		String company = extractCompanyName(query);
		if (company.isBlank()) {
			return List.of();
		}
		try {
			String symbol = resolveSymbol(company);
			if (symbol == null) {
				return List.of();
			}
			String json = this.restClient.get()
				.uri(UriComponentsBuilder.fromUriString(this.properties.cnbcQuoteUrl())
					.queryParam("symbols", symbol)
					.queryParam("requestMethod", "itv")
					.queryParam("noform", "1")
					.queryParam("partnerId", "2")
					.queryParam("output", "json")
					.queryParam("exthrs", "1")
					.queryParam("events", "1")
					.build()
					.encode()
					.toUri())
				.header(HttpHeaders.USER_AGENT, USER_AGENT)
				.retrieve()
				.body(String.class);
			if (json == null) {
				return List.of();
			}
			JsonNode entry = OBJECT_MAPPER.readTree(json)
				.path("FormattedQuoteResult")
				.path("FormattedQuote")
				.get(0);
			if (entry == null || entry.path("last").asText("").isBlank()) {
				return List.of();
			}
			String name = entry.path("name").asText(symbol);
			String snippet = String.format(Locale.ROOT, "Live stock quote for %s (%s): $%s, %s (%s), as of %s.",
					name, symbol, entry.path("last").asText(""), entry.path("change").asText(""),
					entry.path("change_pct").asText(""), entry.path("last_time").asText(""));
			String url = "https://www.cnbc.com/quotes/" + symbol;
			logger.debug("Resolved live quote for {} ({})", company, symbol);
			return List.of(new WebResult(name + " (" + symbol + ") Stock Quote", url, snippet));
		}
		catch (RuntimeException | JsonProcessingException ex) {
			logger.debug("Could not look up stock quote for {}: {}", company, ex.getMessage());
			return List.of();
		}
	}

	private String resolveSymbol(String company) {
		Matcher direct = TICKER_IN_TEXT.matcher(company.toUpperCase(Locale.ROOT));
		if (direct.find()) {
			return direct.group(1);
		}
		String fromYahoo = lookupSymbolViaYahoo(company);
		if (fromYahoo != null) {
			return fromYahoo;
		}
		for (WebResult item : this.newsClient.search(company + " stock price", 8)) {
			Matcher matcher = TICKER_IN_TEXT.matcher(item.title());
			if (matcher.find()) {
				return matcher.group(1);
			}
		}
		return null;
	}

	private String lookupSymbolViaYahoo(String company) {
		try {
			URI uri = UriComponentsBuilder.fromUriString(this.properties.yahooSearchUrl())
				.queryParam("q", company)
				.queryParam("quotesCount", 5)
				.queryParam("newsCount", 0)
				.build()
				.encode()
				.toUri();
			String json = this.restClient.get()
				.uri(uri)
				.header(HttpHeaders.USER_AGENT, USER_AGENT)
				.retrieve()
				.body(String.class);
			if (json == null) {
				return null;
			}
			for (JsonNode hit : OBJECT_MAPPER.readTree(json).path("quotes")) {
				if (!"EQUITY".equals(hit.path("quoteType").asText())) {
					continue;
				}
				String symbol = hit.path("symbol").asText("");
				if (symbol.matches("[A-Z]{1,5}")) {
					return symbol;
				}
			}
		}
		catch (RuntimeException | JsonProcessingException ex) {
			logger.debug("Yahoo symbol lookup for {} unavailable: {}", company, ex.getMessage());
		}
		return null;
	}

	static String extractCompanyName(String query) {
		String cleaned = NOISE_WORDS.matcher(query).replaceAll(" ");
		cleaned = cleaned.replaceAll("[^\\p{L}\\p{N}&. -]", " ").replaceAll("\\s+", " ").trim();
		return cleaned;
	}

}
