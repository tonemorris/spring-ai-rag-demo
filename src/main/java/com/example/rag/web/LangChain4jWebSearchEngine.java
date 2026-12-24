package com.example.rag.web;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import dev.langchain4j.web.search.WebSearchEngine;
import dev.langchain4j.web.search.WebSearchInformationResult;
import dev.langchain4j.web.search.WebSearchOrganicResult;
import dev.langchain4j.web.search.WebSearchRequest;
import dev.langchain4j.web.search.WebSearchResults;
import org.springframework.util.StringUtils;

/**
 * Adapts the multi-provider REST {@link WebSearchClient} (Tavily / Brave / DuckDuckGo)
 * to LangChain4j's {@link WebSearchEngine} so it can be used in a RAG pipeline.
 */
public class LangChain4jWebSearchEngine implements WebSearchEngine {

	private static final Logger logger = LoggerFactory.getLogger(LangChain4jWebSearchEngine.class);

	private final WebSearchClient client;

	private final WebSearchProperties properties;

	public LangChain4jWebSearchEngine(WebSearchClient client, WebSearchProperties properties) {
		this.client = client;
		this.properties = properties;
	}

	@Override
	public WebSearchResults search(WebSearchRequest request) {
		if (request == null || !StringUtils.hasText(request.searchTerms())) {
			return emptyResults();
		}
		int maxResults = this.properties.maxResults();
		if (request.maxResults() != null) {
			maxResults = Math.min(Math.max(request.maxResults(), 1), maxResults);
		}

		try {
			List<WebResult> results = this.client.search(request.searchTerms().trim(), maxResults);
			List<WebSearchOrganicResult> organic = new ArrayList<>();
			for (WebResult result : results) {
				URI uri = toUri(result.url());
				if (uri == null) {
					continue;
				}
				String title = StringUtils.hasText(result.title()) ? result.title() : uri.getHost();
				String snippet = result.snippet() == null ? "" : result.snippet();
				organic.add(WebSearchOrganicResult.from(title, uri, snippet, snippet));
			}
			return WebSearchResults.from(WebSearchInformationResult.from((long) organic.size()), organic);
		}
		catch (IllegalArgumentException | IllegalStateException ex) {
			// Degrade gracefully: local vector context still answers the question.
			logger.warn("Web search via {} failed: {}", this.client.providerName(), ex.getMessage());
			return emptyResults();
		}
	}

	private static WebSearchResults emptyResults() {
		return WebSearchResults.from(WebSearchInformationResult.from(0L), List.of());
	}

	private static URI toUri(String url) {
		if (!StringUtils.hasText(url)) {
			return null;
		}
		try {
			return URI.create(url.trim());
		}
		catch (IllegalArgumentException ex) {
			logger.debug("Ignoring invalid search result URL: {}", url);
			return null;
		}
	}

}
