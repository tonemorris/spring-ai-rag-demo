package com.example.rag.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import com.fasterxml.jackson.databind.ObjectMapper;

class WebSearchClientsTest {

	private static final ObjectMapper MAPPER = new ObjectMapper();

	@Test
	void duckDuckGoLiteParserExtractsTitlesSnippetsAndDecodedUrls() {
		String html = """
				<html><body><table class="results">
				<tr><td><a class="result-link" href="//duckduckgo.com/l/?uddg=https%3A%2F%2Fdocs.spring.io%2Fspring-ai&amp;rut=abc">Spring AI</a></td></tr>
				<tr><td class="result-snippet">Spring AI documentation.</td></tr>
				<tr><td><a class="result-link" href="https://spring.io/blog">Spring Blog</a></td></tr>
				<tr><td class="result-snippet">Latest news.</td></tr>
				</table></body></html>
				""";

		List<WebResult> results = DuckDuckGoWebSearchClient.parseResults(html, 5);

		assertThat(results).containsExactly(new WebResult("Spring AI", "https://docs.spring.io/spring-ai",
				"Spring AI documentation."), new WebResult("Spring Blog", "https://spring.io/blog", "Latest news."));
	}

	@Test
	void duckDuckGoHtmlParserWorksAsFallback() {
		String html = """
				<html><body><div class="result">
				<a class="result__a" href="//duckduckgo.com/l/?uddg=https%3A%2F%2Fexample.org%2Fguide">Guide</a>
				<div class="result__snippet">A helpful guide</div>
				</div></body></html>
				""";

		assertThat(DuckDuckGoWebSearchClient.parseResults(html, 5))
			.containsExactly(new WebResult("Guide", "https://example.org/guide", "A helpful guide"));
	}

	@Test
	void duckDuckGoParserDetectsBotChallenge() {
		assertThatThrownBy(() -> DuckDuckGoWebSearchClient.parseResults("<html><div class='anomaly-modal'></div></html>", 5))
			.isInstanceOf(IllegalStateException.class)
			.hasMessageContaining("TAVILY_API_KEY");
	}

	@Test
	void googleNewsRssParserExtractsHeadlinesLinksAndDescriptions() {
		String xml = """
				<?xml version="1.0"?><rss version="2.0"><channel>
				<item><title>Wells Fargo Rises - Yahoo Finance</title>
				<link>https://news.google.com/rss/articles/abc</link>
				<description>&lt;a href="https://finance.yahoo.com"&gt;Wells Fargo&lt;/a&gt; gains today.</description></item>
				</channel></rss>
				""";

		assertThat(GoogleNewsRssWebSearchClient.parseResults(xml, 5)).containsExactly(
				new WebResult("Wells Fargo Rises - Yahoo Finance", "https://news.google.com/rss/articles/abc",
						"Wells Fargo gains today."));
	}

	@Test
	void wikipediaParserExtractsTitlesUrlsAndCleanSnippets() throws Exception {
		String json = """
				{"query":{"search":[
				  {"title":"Retrieval-augmented generation","snippet":"<span class='searchmatch'>Retrieval</span> augments LLM answers."},
				  {"title":"Wells Fargo","snippet":"American bank."}
				]}}
				""";

		List<WebResult> results = WikipediaWebSearchClient.parseResults(MAPPER.readTree(json), 5);

		assertThat(results).containsExactly(
				new WebResult("Retrieval-augmented generation",
						"https://en.wikipedia.org/wiki/Retrieval-augmented_generation",
						"Retrieval augments LLM answers."),
				new WebResult("Wells Fargo", "https://en.wikipedia.org/wiki/Wells_Fargo", "American bank."));
	}

	@Test
	void stockQuoteClientExtractsCompanyNameFromPriceQuestions() {
		assertThat(StockQuoteWebSearchClient.extractCompanyName("What is the current stock price of Wells Fargo?"))
			.isEqualTo("Wells Fargo");
		assertThat(StockQuoteWebSearchClient.extractCompanyName("How much is Apple stock worth today?"))
			.isEqualTo("Apple");
	}

	@Test
	void webPageFetcherConvertsHtmlToTrimmedText() {
		WebPageFetcher.FetchedPage page = WebPageFetcher.toFetchedPage("https://example.com",
				"<html><head><title>  Demo  </title><style>p{color:red}</style></head>"
						+ "<body><script>bad()</script><h1>Hello</h1><p>World</p></body></html>",
				true, 100);

		assertThat(page.title()).isEqualTo("Demo");
		assertThat(page.text()).isEqualTo("Hello World");
	}

	@Test
	void webPageFetcherTruncatesLongText() {
		WebPageFetcher.FetchedPage page = WebPageFetcher.toFetchedPage("https://example.com", "x".repeat(600), false,
				100);

		assertThat(page.text()).hasSize(103).endsWith("...");
	}

	@Test
	void webPageFetcherBlocksPrivateAndNonHttpUrls() {
		assertThatThrownBy(() -> WebPageFetcher.validatePublicUrl("http://localhost:8080/admin"))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> WebPageFetcher.validatePublicUrl("http://127.0.0.1:8080"))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> WebPageFetcher.validatePublicUrl("http://169.254.169.254/latest/meta-data"))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> WebPageFetcher.validatePublicUrl("file:///etc/passwd"))
			.isInstanceOf(IllegalArgumentException.class);
		assertThat(WebPageFetcher.validatePublicUrl("https://example.com/article"))
			.isEqualTo(URI.create("https://example.com/article"));
	}

	@Test
	void configurationSelectsSearchProviderAutomatically() {
		RestClient restClient = mock(RestClient.class);
		WebSearchConfiguration configuration = new WebSearchConfiguration();

		WebSearchProperties tavily = new WebSearchProperties(true, "auto", "tvly-key", null, null, null, null, null,
				null, null, null, 5, java.time.Duration.ofSeconds(8), 8000, 2);
		assertThat(configuration.webSearchClient(restClient, tavily)).isInstanceOf(TavilyWebSearchClient.class);

		WebSearchProperties brave = new WebSearchProperties(true, "auto", null, "brave-key", null, null, null, null,
				null, null, null, 5, java.time.Duration.ofSeconds(8), 8000, 2);
		assertThat(configuration.webSearchClient(restClient, brave)).isInstanceOf(BraveWebSearchClient.class);

		WebSearchProperties noKey = WebSearchProperties.defaults();
		assertThat(configuration.webSearchClient(restClient, noKey)).isInstanceOf(NoKeyWebSearchClient.class);

		WebSearchProperties ddg = new WebSearchProperties(true, "duckduckgo", null, null, null, null, null, null, null,
				null, null, 5, java.time.Duration.ofSeconds(8), 8000, 2);
		assertThat(configuration.webSearchClient(restClient, ddg)).isInstanceOf(DuckDuckGoWebSearchClient.class);
	}

	@Test
	void tavilyClientParsesApiResponse() throws Exception {
		RestClient restClient = mock(RestClient.class, org.mockito.Answers.RETURNS_DEEP_STUBS);
		WebSearchProperties properties = new WebSearchProperties(true, "tavily", "tvly-key", null, null, null, null,
				null, null, null, null, 5, java.time.Duration.ofSeconds(8), 8000, 2);
		String json = """
				{"results":[{"title":"Tavily Result","url":"https://tavily.com/doc","content":"Snippet"}]}
				""";
		RestClient.RequestBodyUriSpec postSpec = mock(RestClient.RequestBodyUriSpec.class,
				org.mockito.Answers.RETURNS_SELF);
		RestClient.RequestBodySpec bodySpec = mock(RestClient.RequestBodySpec.class,
				org.mockito.Answers.RETURNS_SELF);
		RestClient.ResponseSpec responseSpec = mock(RestClient.ResponseSpec.class);
		when(restClient.post()).thenReturn(postSpec);
		when(postSpec.uri(any(String.class))).thenReturn(bodySpec);
		when(bodySpec.contentType(any())).thenReturn(bodySpec);
		when(bodySpec.accept(any())).thenReturn(bodySpec);
		when(bodySpec.body(any())).thenReturn(bodySpec);
		when(bodySpec.retrieve()).thenReturn(responseSpec);
		when(responseSpec.body(com.fasterxml.jackson.databind.JsonNode.class)).thenReturn(MAPPER.readTree(json));

		List<WebResult> results = new TavilyWebSearchClient(restClient, properties).search("query", 5);

		assertThat(results).containsExactly(new WebResult("Tavily Result", "https://tavily.com/doc", "Snippet"));
	}

}
