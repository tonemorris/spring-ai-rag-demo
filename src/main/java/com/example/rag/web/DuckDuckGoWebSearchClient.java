package com.example.rag.web;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * No-API-key REST client for DuckDuckGo Lite (HTML endpoint).
 * <p>
 * DuckDuckGo may rate-limit or present a bot challenge; in that case callers should
 * configure {@code TAVILY_API_KEY} or {@code BRAVE_API_KEY} for a stable API.
 */
public class DuckDuckGoWebSearchClient implements WebSearchClient {

	private static final String BROWSER_USER_AGENT = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) "
			+ "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";

	private static final Logger logger = LoggerFactory.getLogger(DuckDuckGoWebSearchClient.class);

	private final RestClient restClient;

	private final WebSearchProperties properties;

	public DuckDuckGoWebSearchClient(RestClient restClient, WebSearchProperties properties) {
		this.restClient = restClient;
		this.properties = properties;
	}

	@Override
	public String providerName() {
		return "duckduckgo";
	}

	@Override
	public List<WebResult> search(String query, int maxResults) {
		URI uri = UriComponentsBuilder.fromUriString(this.properties.duckduckgoUrl())
			.queryParam("q", query)
			.build()
			.encode()
			.toUri();

		logger.debug("Searching DuckDuckGo at {}", uri);
		String html = this.restClient.get()
			.uri(uri)
			.header(HttpHeaders.USER_AGENT, BROWSER_USER_AGENT)
			.header(HttpHeaders.ACCEPT, MediaType.TEXT_HTML_VALUE)
			.retrieve()
			.body(String.class);

		return html == null ? List.of() : parseResults(html, maxResults);
	}

	static List<WebResult> parseResults(String html, int maxResults) {
		Document doc = Jsoup.parse(html, "https://duckduckgo.com/");
		if (doc.selectFirst(".anomaly-modal, #challenge-form, .captcha") != null) {
			throw new IllegalStateException(
					"DuckDuckGo returned a bot challenge. Set TAVILY_API_KEY or BRAVE_API_KEY "
							+ "for reliable web search (rag.web.provider=auto).");
		}

		List<WebResult> results = new ArrayList<>();
		WebResult lastResult = null;

		// DuckDuckGo Lite layout: link row followed by snippet row.
		for (Element row : doc.select("tr")) {
			Element link = row.selectFirst("a.result-link");
			if (link != null) {
				String url = unwrapRedirect(link.attr("abs:href"));
				if (url != null) {
					lastResult = new WebResult(link.text().trim(), url, "");
					results.add(lastResult);
					if (results.size() >= maxResults) {
						return results;
					}
				}
				continue;
			}
			Element snippet = row.selectFirst("td.result-snippet");
			if (snippet != null && lastResult != null) {
				results.set(results.size() - 1,
						new WebResult(lastResult.title(), lastResult.url(), snippet.text().trim()));
			}
		}

		// DuckDuckGo HTML layout fallback.
		if (results.isEmpty()) {
			Elements blocks = doc.select("div.result");
			for (Element block : blocks) {
				Element link = block.selectFirst("a.result__a");
				if (link == null) {
					continue;
				}
				String url = unwrapRedirect(link.attr("abs:href"));
				if (url == null) {
					continue;
				}
				Element snippet = block.selectFirst(".result__snippet");
				results.add(new WebResult(link.text().trim(), url, snippet == null ? "" : snippet.text().trim()));
				if (results.size() >= maxResults) {
					break;
				}
			}
		}

		return results;
	}

	private static String unwrapRedirect(String href) {
		if (href == null || href.isBlank()) {
			return null;
		}
		String destination = href.startsWith("//") ? "https:" + href : href;
		try {
			URI uri = URI.create(href);
			if (uri.getHost() != null && uri.getHost().endsWith("duckduckgo.com") && uri.getRawQuery() != null) {
				for (String param : uri.getRawQuery().split("&")) {
					String[] pair = param.split("=", 2);
					if (pair.length == 2 && ("uddg".equals(pair[0]) || "q".equals(pair[0]))) {
						destination = URLDecoder.decode(pair[1], StandardCharsets.UTF_8);
						break;
					}
				}
			}
		}
		catch (IllegalArgumentException ex) {
			return null;
		}
		return destination.startsWith("http://") || destination.startsWith("https://") ? destination : null;
	}

}
