package com.example.rag.web;

import java.net.HttpURLConnection;
import java.io.IOException;
import java.time.Duration;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import dev.langchain4j.rag.content.retriever.ContentRetriever;
import dev.langchain4j.web.search.WebSearchEngine;

@Configuration
@ConditionalOnProperty(prefix = "rag.web", name = "enabled", havingValue = "true", matchIfMissing = true)
public class WebSearchConfiguration {

	@Bean
	RestClient webRestClient(WebSearchProperties properties) {
		Duration timeout = properties.timeout();
		// Redirects are followed manually after validating each target URL (SSRF protection).
		SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory() {
			@Override
			protected void prepareConnection(HttpURLConnection connection, String httpMethod) throws IOException {
				super.prepareConnection(connection, httpMethod);
				connection.setInstanceFollowRedirects(false);
			}
		};
		requestFactory.setConnectTimeout(timeout);
		requestFactory.setReadTimeout(timeout);
		return RestClient.builder()
			.requestFactory(requestFactory)
			.defaultHeader("User-Agent", "SpringAiRagDemo/1.0 (+https://github.com/tonemorris/spring-ai-rag-demo)")
			.build();
	}

	@Bean
	WebSearchClient webSearchClient(RestClient webRestClient, WebSearchProperties properties) {
		String provider = properties.provider();
		if ("auto".equals(provider)) {
			if (properties.hasTavilyKey()) {
				provider = "tavily";
			}
			else if (properties.hasBraveKey()) {
				provider = "brave";
			}
			else {
				provider = "no-key";
			}
		}

		return switch (provider) {
			case "tavily" -> new TavilyWebSearchClient(webRestClient, properties);
			case "brave" -> new BraveWebSearchClient(webRestClient, properties);
			case "wikipedia" -> new WikipediaWebSearchClient(webRestClient, properties);
			case "google-news" -> new GoogleNewsRssWebSearchClient(webRestClient, properties);
			case "no-key" -> new NoKeyWebSearchClient(webRestClient, properties);
			case "duckduckgo" -> new DuckDuckGoWebSearchClient(webRestClient, properties);
			default -> throw new IllegalArgumentException("Unsupported web search provider: " + provider);
		};
	}

	@Bean
	WebPageFetcher webPageFetcher(RestClient webRestClient, WebSearchProperties properties) {
		return new WebPageFetcher(webRestClient, properties);
	}

	@Bean
	WebSearchEngine langChain4jWebSearchEngine(WebSearchClient webSearchClient, WebSearchProperties properties) {
		return new LangChain4jWebSearchEngine(webSearchClient, properties);
	}

	@Bean
	EspnScoreboardContentRetriever espnScoreboardContentRetriever(RestClient webRestClient) {
		return new EspnScoreboardContentRetriever(webRestClient);
	}

	@Bean
	WebResearchPipeline webResearchPipeline(WebSearchEngine webSearchEngine, WebPageFetcher webPageFetcher,
			EspnScoreboardContentRetriever espnScoreboardContentRetriever, RestClient webRestClient,
			WebSearchProperties properties) {
		WeatherContentRetriever weather = new WeatherContentRetriever(webRestClient);
		ContentRetriever liveData = query -> weather.handles(query.text())
				? weather.retrieve(query) : espnScoreboardContentRetriever.retrieve(query);
		return new WebResearchPipeline(webSearchEngine, webPageFetcher, liveData, properties);
	}

}
