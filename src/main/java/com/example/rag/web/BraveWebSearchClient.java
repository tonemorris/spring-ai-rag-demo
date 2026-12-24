package com.example.rag.web;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * REST client for the Brave Web Search API (https://api.search.brave.com/res/v1/web/search).
 */
public class BraveWebSearchClient implements WebSearchClient {

	private final RestClient restClient;

	private final WebSearchProperties properties;

	public BraveWebSearchClient(RestClient restClient, WebSearchProperties properties) {
		this.restClient = restClient;
		this.properties = properties;
	}

	@Override
	public String providerName() {
		return "brave";
	}

	@Override
	public List<WebResult> search(String query, int maxResults) {
		if (!this.properties.hasBraveKey()) {
			throw new IllegalStateException("BRAVE_API_KEY is required when rag.web.provider=brave");
		}

		URI uri = UriComponentsBuilder.fromUriString(this.properties.braveUrl())
			.queryParam("q", query)
			.queryParam("count", maxResults)
			.build()
			.encode()
			.toUri();

		JsonNode root = this.restClient.get()
			.uri(uri)
			.accept(org.springframework.http.MediaType.APPLICATION_JSON)
			.header("X-Subscription-Token", this.properties.braveApiKey())
			.retrieve()
			.body(JsonNode.class);

		List<WebResult> results = new ArrayList<>();
		JsonNode web = root == null ? null : root.path("web").path("results");
		if (web == null || !web.isArray()) {
			return results;
		}
		for (JsonNode item : web) {
			String url = text(item, "url");
			String title = text(item, "title");
			String snippet = text(item, "description");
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
