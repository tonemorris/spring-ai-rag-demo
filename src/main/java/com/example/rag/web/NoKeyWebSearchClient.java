package com.example.rag.web;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.client.RestClient;

/**
 * Default no-API-key search backend for {@code auto} mode. Combines reliable public
 * REST sources: live stock quotes for price questions, general knowledge from
 * Wikipedia, and current information from Google News RSS. Individual source failures
 * are ignored so the remaining sources still feed the LangChain4j pipeline.
 */
public class NoKeyWebSearchClient implements WebSearchClient {

	private static final Logger logger = LoggerFactory.getLogger(NoKeyWebSearchClient.class);

	private final StockQuoteWebSearchClient quoteClient;

	private final WikipediaWebSearchClient wikipediaClient;

	private final GoogleNewsRssWebSearchClient newsClient;

	public NoKeyWebSearchClient(RestClient restClient, WebSearchProperties properties) {
		this.quoteClient = new StockQuoteWebSearchClient(restClient, properties);
		this.wikipediaClient = new WikipediaWebSearchClient(restClient, properties);
		this.newsClient = new GoogleNewsRssWebSearchClient(restClient, properties);
	}

	@Override
	public String providerName() {
		return "auto (stock quote + wikipedia + google news)";
	}

	@Override
	public List<WebResult> search(String query, int maxResults) {
		List<WebResult> quotes = safeSearch(this.quoteClient, query, maxResults);
		List<WebResult> wiki = safeSearch(this.wikipediaClient, query, maxResults);
		List<WebResult> news = safeSearch(this.newsClient, query, maxResults);

		List<WebResult> merged = new ArrayList<>();
		Set<String> seen = new HashSet<>();
		boolean wantsNews = query.toLowerCase().matches(".*\\b(today|current|latest|recent|now|news|202\\d)\\b.*");
		addAll(merged, seen, quotes, maxResults);
		addAll(merged, seen, wantsNews ? news : wiki, maxResults);
		addAll(merged, seen, wantsNews ? wiki : news, maxResults);
		return merged;
	}

	private static List<WebResult> safeSearch(WebSearchClient client, String query, int maxResults) {
		try {
			return client.search(query, maxResults);
		}
		catch (RuntimeException ex) {
			logger.debug("{} search failed: {}", client.providerName(), ex.getMessage());
			return List.of();
		}
	}

	private static void addAll(List<WebResult> target, Set<String> seen, List<WebResult> source, int maxResults) {
		for (WebResult result : source) {
			if (target.size() >= maxResults) {
				return;
			}
			if (seen.add(result.url())) {
				target.add(result);
			}
		}
	}

}
