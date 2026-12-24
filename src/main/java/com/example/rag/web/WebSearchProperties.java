package com.example.rag.web;

import java.time.Duration;
import java.util.Locale;
import java.util.Set;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "rag.web")
public record WebSearchProperties(boolean enabled, String provider, String tavilyApiKey, String braveApiKey,
		String tavilyUrl, String braveUrl, String googleNewsUrl, String wikipediaUrl, String yahooSearchUrl,
		String cnbcQuoteUrl, String duckduckgoUrl, int maxResults, Duration timeout, int maxPageCharacters,
		int maxPagesToFetch) {

	private static final Set<String> PROVIDERS = Set.of("auto", "tavily", "brave", "wikipedia", "google-news",
			"duckduckgo");

	public WebSearchProperties {
		provider = provider == null ? "auto" : provider.trim().toLowerCase(Locale.ROOT);
		if (!PROVIDERS.contains(provider)) {
			throw new IllegalArgumentException("rag.web.provider must be one of: " + PROVIDERS);
		}
		tavilyUrl = tavilyUrl == null || tavilyUrl.isBlank() ? "https://api.tavily.com/search" : tavilyUrl;
		braveUrl = braveUrl == null || braveUrl.isBlank() ? "https://api.search.brave.com/res/v1/web/search" : braveUrl;
		googleNewsUrl = googleNewsUrl == null || googleNewsUrl.isBlank() ? "https://news.google.com/rss/search"
				: googleNewsUrl;
		wikipediaUrl = wikipediaUrl == null || wikipediaUrl.isBlank() ? "https://en.wikipedia.org/w/api.php"
				: wikipediaUrl;
		yahooSearchUrl = yahooSearchUrl == null || yahooSearchUrl.isBlank()
				? "https://query1.finance.yahoo.com/v1/finance/search" : yahooSearchUrl;
		cnbcQuoteUrl = cnbcQuoteUrl == null || cnbcQuoteUrl.isBlank()
				? "https://quote.cnbc.com/quote-html-webservice/restQuote/symbolType/symbol" : cnbcQuoteUrl;
		duckduckgoUrl = duckduckgoUrl == null || duckduckgoUrl.isBlank() ? "https://lite.duckduckgo.com/lite/"
				: duckduckgoUrl;
		if (maxResults <= 0 || maxResults > 10) {
			throw new IllegalArgumentException("rag.web.max-results must be between 1 and 10");
		}
		if (timeout == null || timeout.isNegative() || timeout.isZero()) {
			throw new IllegalArgumentException("rag.web.timeout must be positive");
		}
		if (maxPageCharacters < 500) {
			throw new IllegalArgumentException("rag.web.max-page-characters must be at least 500");
		}
		if (maxPagesToFetch < 0 || maxPagesToFetch > maxResults) {
			throw new IllegalArgumentException("rag.web.max-pages-to-fetch must be between 0 and max-results");
		}
	}

	public static WebSearchProperties defaults() {
		return new WebSearchProperties(true, "auto", null, null, null, null, null, null, null, null, null, 5,
				Duration.ofSeconds(8), 8000, 2);
	}

	public boolean hasTavilyKey() {
		return tavilyApiKey != null && !tavilyApiKey.isBlank();
	}

	public boolean hasBraveKey() {
		return braveApiKey != null && !braveApiKey.isBlank();
	}

}
