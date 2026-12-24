package com.example.rag.web;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.jsoup.parser.Parser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * No-API-key REST client for Google News RSS search. Reliable for current events,
 * company news, weather, and other time-sensitive questions.
 */
public class GoogleNewsRssWebSearchClient implements WebSearchClient {

	private static final Logger logger = LoggerFactory.getLogger(GoogleNewsRssWebSearchClient.class);

	private static final String BROWSER_USER_AGENT = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) "
			+ "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

	private final RestClient restClient;

	private final WebSearchProperties properties;

	public GoogleNewsRssWebSearchClient(RestClient restClient, WebSearchProperties properties) {
		this.restClient = restClient;
		this.properties = properties;
	}

	@Override
	public String providerName() {
		return "google-news-rss";
	}

	@Override
	public List<WebResult> search(String query, int maxResults) {
		URI uri = UriComponentsBuilder.fromUriString(this.properties.googleNewsUrl())
			.queryParam("q", query)
			.queryParam("hl", "en-US")
			.queryParam("gl", "US")
			.queryParam("ceid", "US:en")
			.build()
			.encode()
			.toUri();

		logger.debug("Searching Google News RSS at {}", uri);
		String xml = this.restClient.get()
			.uri(uri)
			.header(HttpHeaders.USER_AGENT, BROWSER_USER_AGENT)
			.retrieve()
			.body(String.class);

		return xml == null ? List.of() : parseResults(xml, maxResults);
	}

	static List<WebResult> parseResults(String xml, int maxResults) {
		List<WebResult> results = new ArrayList<>();
		for (Element item : Jsoup.parse(xml, "", Parser.xmlParser()).select("item")) {
			String title = item.selectFirst("title") == null ? "" : item.selectFirst("title").text().trim();
			String url = item.selectFirst("link") == null ? "" : item.selectFirst("link").text().trim();
			String description = item.selectFirst("description") == null ? "" : item.selectFirst("description").text();
			String snippet = Jsoup.parse(description).text().trim();
			if (title.isEmpty() || !url.startsWith("http")) {
				continue;
			}
			results.add(new WebResult(title, url, snippet));
			if (results.size() >= maxResults) {
				break;
			}
		}
		return results;
	}

}
