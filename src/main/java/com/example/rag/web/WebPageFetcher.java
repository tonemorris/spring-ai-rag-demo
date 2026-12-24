package com.example.rag.web;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClient;

/**
 * Fetches a public web page with REST, converts HTML to plain text, and caps response size.
 * Private/loopback/link-local addresses and unchecked redirects are blocked to avoid SSRF.
 */
public class WebPageFetcher {

	private static final int MAX_REDIRECTS = 3;

	private final RestClient restClient;

	private final WebSearchProperties properties;

	public WebPageFetcher(RestClient restClient, WebSearchProperties properties) {
		this.restClient = restClient;
		this.properties = properties;
	}

	public FetchedPage fetch(String url) {
		URI current = validatePublicUrl(url);
		for (int redirect = 0; redirect <= MAX_REDIRECTS; redirect++) {
			URI target = current;
			ResponseEntity<String> response = this.restClient.get()
				.uri(target)
				.header(HttpHeaders.USER_AGENT,
						"Mozilla/5.0 (compatible; SpringAiRagDemo/1.0; +https://github.com/tonemorris/spring-ai-rag-demo)")
				.accept(MediaType.TEXT_HTML, MediaType.TEXT_PLAIN, MediaType.APPLICATION_JSON)
				.exchange((request, clientResponse) -> {
					if (clientResponse.getStatusCode().is3xxRedirection()) {
						return ResponseEntity.status(clientResponse.getStatusCode())
							.header(HttpHeaders.LOCATION,
									clientResponse.getHeaders().getFirst(HttpHeaders.LOCATION) == null ? ""
											: clientResponse.getHeaders().getFirst(HttpHeaders.LOCATION))
							.build();
					}
					if (clientResponse.getStatusCode().isError()) {
						throw new IllegalStateException("Web fetch failed with HTTP "
								+ clientResponse.getStatusCode().value() + " for " + target);
					}
					MediaType contentType = clientResponse.getHeaders().getContentType();
					Charset charset = contentType != null && contentType.getCharset() != null
							? contentType.getCharset() : StandardCharsets.UTF_8;
					int maxBytes = (int) Math.min(this.properties.maxPageCharacters() * 4L, 512 * 1024L);
					String body;
					try (InputStream inputStream = clientResponse.getBody()) {
						body = inputStream == null ? "" : new String(inputStream.readNBytes(maxBytes), charset);
					}
					catch (IOException ex) {
						throw new IllegalStateException("Failed to read web page: " + target, ex);
					}
					return ResponseEntity.status(clientResponse.getStatusCode())
						.headers(clientResponse.getHeaders())
						.body(body);
				});

			if (response.getStatusCode().is3xxRedirection()) {
				String location = response.getHeaders().getFirst(HttpHeaders.LOCATION);
				if (location == null || location.isBlank() || redirect == MAX_REDIRECTS) {
					throw new IllegalStateException("Too many or empty redirects while fetching " + current);
				}
				current = validatePublicUrl(current.resolve(location).toString());
				continue;
			}

			String body = response.getBody() == null ? "" : response.getBody();
			boolean isHtml = response.getHeaders().getContentType() != null
					&& (MediaType.TEXT_HTML.isCompatibleWith(response.getHeaders().getContentType())
							|| body.contains("<html") || body.contains("<body"));
			return toFetchedPage(current.toString(), body, isHtml, this.properties.maxPageCharacters());
		}

		throw new IllegalStateException("Too many redirects while fetching " + url);
	}

	static FetchedPage toFetchedPage(String url, String body, boolean isHtml, int maxCharacters) {
		String title = "";
		String text;
		if (isHtml) {
			Document doc = Jsoup.parse(body);
			title = doc.title() == null ? "" : doc.title().trim();
			doc.select("script, style, nav, footer, header, noscript").remove();
			text = doc.body() == null ? "" : doc.body().text();
		}
		else {
			text = body;
		}
		text = text.replaceAll("\\s+", " ").trim();
		if (text.length() > maxCharacters) {
			text = text.substring(0, maxCharacters) + "...";
		}
		return new FetchedPage(url, title, text);
	}

	static URI validatePublicUrl(String url) {
		if (url == null || url.isBlank()) {
			throw new IllegalArgumentException("url must not be blank");
		}
		URI uri;
		try {
			uri = URI.create(url.trim());
		}
		catch (IllegalArgumentException ex) {
			throw new IllegalArgumentException("Invalid URL: " + url, ex);
		}
		String scheme = uri.getScheme();
		String host = uri.getHost();
		if (scheme == null || (!scheme.equalsIgnoreCase("http") && !scheme.equalsIgnoreCase("https"))
				|| host == null || host.isBlank()) {
			throw new IllegalArgumentException("Only public http(s) URLs with a hostname are allowed: " + url);
		}
		if (host.equalsIgnoreCase("localhost") || host.endsWith(".localhost")) {
			throw new IllegalArgumentException("Local URLs are not allowed: " + url);
		}
		try {
			InetAddress[] addresses = InetAddress.getAllByName(host);
			if (addresses.length == 0) {
				throw new IllegalArgumentException("Could not resolve host: " + host);
			}
			for (InetAddress address : addresses) {
				if (address.isLoopbackAddress() || address.isLinkLocalAddress() || address.isSiteLocalAddress()
						|| address.isAnyLocalAddress() || address.isMulticastAddress()) {
					throw new IllegalArgumentException("Private or local URLs are not allowed: " + url);
				}
			}
		}
		catch (UnknownHostException ex) {
			throw new IllegalArgumentException("Could not resolve host: " + host, ex);
		}
		return uri;
	}

	public record FetchedPage(String url, String title, String text) {
	}

}
