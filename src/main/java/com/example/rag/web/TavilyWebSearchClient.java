package com.example.rag.web;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

/**
 * REST client for the Tavily Search API (https://docs.tavily.com).
 */
public class TavilyWebSearchClient implements WebSearchClient {

	private final RestClient restClient;

	private final WebSearchProperties properties;

	public TavilyWebSearchClient(RestClient restClient, WebSearchProperties properties) {
		this.restClient = restClient;
		this.properties = properties;
	}

	@Override
	public String providerName() {
		return "tavily";
	}

	@Override
	public List<WebResult> search(String query, int maxResults) {
		if (!this.properties.hasTavilyKey()) {
			throw new IllegalStateException("TAVILY_API_KEY is required when rag.web.provider=tavily");
		}

		Map<String, Object> body = new HashMap<>();
		body.put("api_key", this.properties.tavilyApiKey());
		body.put("query", query);
		body.put("search_depth", "basic");
		body.put("max_results", maxResults);

		JsonNode root = this.restClient.post()
			.uri(this.properties.tavilyUrl())
			.contentType(MediaType.APPLICATION_JSON)
			.accept(MediaType.APPLICATION_JSON)
			.body(body)
			.retrieve()
			.body(JsonNode.class);

		List<WebResult> results = new ArrayList<>();
		if (root == null || !root.has("results")) {
			return results;
		}
		for (JsonNode item : root.get("results")) {
			String url = text(item, "url");
			String title = text(item, "title");
			String snippet = text(item, "content");
			if (url != null && !url.isBlank()) {
				results.add(new WebResult(title == null ? url : title, url, snippet == null ? "" : snippet));
			}
			if (results.size() >= maxResults) {
				break;
			}
		}
		return results;
	}

	private static String text(JsonNode node, String field) {
		JsonNode value = node.get(field);
		return value == null || value.isNull() ? null : value.asText();
	}

}
