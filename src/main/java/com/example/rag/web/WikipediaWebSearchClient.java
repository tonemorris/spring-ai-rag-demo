package com.example.rag.web;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.jsoup.Jsoup;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * No-API-key REST client for the Wikipedia search API. Provides general-knowledge
 * web results that the pipeline can fetch and inject alongside vector context.
 */
public class WikipediaWebSearchClient implements WebSearchClient {

	private static final Logger logger = LoggerFactory.getLogger(WikipediaWebSearchClient.class);

	private static final String USER_AGENT = "SpringAiRagDemo/1.0 (+https://github.com/tonemorris/spring-ai-rag-demo)";

	private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

	private final RestClient restClient;

	private final WebSearchProperties properties;

	public WikipediaWebSearchClient(RestClient restClient, WebSearchProperties properties) {
		this.restClient = restClient;
		this.properties = properties;
	}

	@Override
	public String providerName() {
		return "wikipedia";
	}

	@Override
	public List<WebResult> search(String query, int maxResults) {
		URI uri = UriComponentsBuilder.fromUriString(this.properties.wikipediaUrl())
			.queryParam("action", "query")
			.queryParam("list", "search")
			.queryParam("srsearch", query)
			.queryParam("srlimit", maxResults)
			.queryParam("format", "json")
			.queryParam("utf8", "1")
			.build()
			.encode()
			.toUri();

		logger.debug("Searching Wikipedia at {}", uri);
		String json = this.restClient.get()
			.uri(uri)
			.header(HttpHeaders.USER_AGENT, USER_AGENT)
			.retrieve()
			.body(String.class);

		if (json == null) {
			return List.of();
		}
		try {
			return parseResults(OBJECT_MAPPER.readTree(json), maxResults);
		}
		catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
			throw new IllegalStateException("Invalid Wikipedia search response", ex);
		}
	}

	static List<WebResult> parseResults(JsonNode body, int maxResults) {
		JsonNode hits = body.path("query").path("search");
		List<WebResult> results = new ArrayList<>();
		if (!hits.isArray()) {
			return results;
		}
		for (JsonNode hit : hits) {
			String title = hit.path("title").asText("");
			String snippet = Jsoup.parse(hit.path("snippet").asText("")).text().trim();
			if (title.isBlank()) {
				continue;
			}
			String url = "https://en.wikipedia.org/wiki/"
					+ URLEncoder.encode(title.replace(' ', '_'), StandardCharsets.UTF_8);
			results.add(new WebResult(title, url, snippet));
			if (results.size() >= maxResults) {
				break;
			}
		}
		return results;
	}

}
