package com.example.rag.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.Test;

import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.rag.content.Content;
import dev.langchain4j.rag.content.retriever.ContentRetriever;
import dev.langchain4j.rag.query.Query;
import dev.langchain4j.web.search.WebSearchEngine;
import dev.langchain4j.web.search.WebSearchRequest;
import dev.langchain4j.web.search.WebSearchResults;

class WebResearchPipelineTest {

	private final WebSearchClient searchClient = mock(WebSearchClient.class);

	private final WebPageFetcher pageFetcher = mock(WebPageFetcher.class);

	private final WebSearchProperties properties = WebSearchProperties.defaults();

	private final WebSearchEngine searchEngine = new LangChain4jWebSearchEngine(this.searchClient, this.properties);

	private final WebResearchPipeline pipeline = new WebResearchPipeline(this.searchEngine, this.pageFetcher,
			this.properties);

	@Test
	void pipelineSearchesAndAutomaticallyFetchesTopResultUrls() {
		when(this.searchClient.search(eq("latest Spring AI release"), anyInt())).thenReturn(List.of(
				new WebResult("Spring AI Docs", "https://docs.spring.io/spring-ai", "Reference docs"),
				new WebResult("Spring Blog", "https://spring.io/blog", "Latest blog posts")));
		when(this.pageFetcher.fetch("https://docs.spring.io/spring-ai"))
			.thenReturn(new WebPageFetcher.FetchedPage("https://docs.spring.io/spring-ai", "Spring AI Reference",
					"Spring AI 2.1.1 is the current release."));
		when(this.pageFetcher.fetch("https://spring.io/blog"))
			.thenReturn(new WebPageFetcher.FetchedPage("https://spring.io/blog", "Spring Blog", "Recent posts."));

		WebResearchPipeline.WebResearchResult result = this.pipeline.research("latest Spring AI release");

		assertThat(result.augmentedQuestion()).contains("latest Spring AI release")
			.contains("Internet research results")
			.contains("Spring AI 2.1.1 is the current release.")
			.contains("https://docs.spring.io/spring-ai");
		assertThat(result.sources()).hasSize(2);
		assertThat(result.sources().get(0)).isEqualTo(new WebSource("Spring AI Reference",
				"https://docs.spring.io/spring-ai", "Title: Spring AI Reference\n"
						+ "URL: https://docs.spring.io/spring-ai\nContent: Spring AI 2.1.1 is the current release."));
		assertThat(result.sources().get(1).url()).isEqualTo("https://spring.io/blog");
		verify(this.searchClient).search("latest Spring AI release", 5);
		verify(this.pageFetcher).fetch("https://docs.spring.io/spring-ai");
		verify(this.pageFetcher).fetch("https://spring.io/blog");
	}

	@Test
	void pipelineCapsNumberOfFetchedPagesAndFallsBackToSnippets() {
		when(this.searchClient.search(eq("hybrid rag"), anyInt())).thenReturn(List.of(
				new WebResult("First", "https://example.com/first", "First snippet"),
				new WebResult("Second", "https://example.com/second", "Second snippet"),
				new WebResult("Third", "https://example.com/third", "Third snippet")));
		when(this.pageFetcher.fetch("https://example.com/first"))
			.thenReturn(new WebPageFetcher.FetchedPage("https://example.com/first", "First Page", "Full first page"));
		when(this.pageFetcher.fetch("https://example.com/second"))
			.thenThrow(new IllegalStateException("HTTP 403"));

		WebResearchPipeline.WebResearchResult result = this.pipeline.research("hybrid rag");

		assertThat(result.sources()).hasSize(3);
		assertThat(result.augmentedQuestion()).contains("Full first page", "Second snippet", "Third snippet");
		verify(this.pageFetcher).fetch("https://example.com/first");
		verify(this.pageFetcher).fetch("https://example.com/second");
		verify(this.pageFetcher, never()).fetch("https://example.com/third");
	}

	@Test
	void pipelineDegradesGracefullyWhenSearchProviderFails() {
		when(this.searchClient.search(eq("broken"), anyInt()))
			.thenThrow(new IllegalStateException("DuckDuckGo returned a bot challenge"));

		WebResearchPipeline.WebResearchResult result = this.pipeline.research("broken");

		assertThat(result.augmentedQuestion()).isEqualTo("broken");
		assertThat(result.sources()).isEmpty();
	}

	@Test
	void disabledPipelineDoesNotCallWeb() {
		WebSearchProperties disabled = new WebSearchProperties(false, "auto", null, null, null, null, null, null, null,
				null, null, 5, java.time.Duration.ofSeconds(8), 8000, 2);
		WebResearchPipeline idle = new WebResearchPipeline(this.searchEngine, this.pageFetcher, disabled);

		assertThat(idle.research("question")).isEqualTo(WebResearchPipeline.WebResearchResult.empty());
		verify(this.searchClient, never()).search(org.mockito.ArgumentMatchers.anyString(), anyInt());
	}

	@Test
	void pipelineIncludesResultsFromLiveDataRetriever() {
		ContentRetriever liveData = query -> List.of(Content.from(TextSegment.from("NBA Christmas Day: 5 games",
				new Metadata().put("url", "https://www.espn.com/nba/scoreboard/_/date/20261225")
					.put("title", "NBA Schedule (ESPN)"))));
		WebResearchPipeline withLiveData = new WebResearchPipeline(this.searchEngine, this.pageFetcher, liveData,
				this.properties);
		when(this.searchClient.search(eq("NBA schedule"), anyInt())).thenReturn(List.of());

		WebResearchPipeline.WebResearchResult result = withLiveData.research("NBA schedule");

		assertThat(result.augmentedQuestion()).contains("NBA Christmas Day: 5 games");
		assertThat(result.sources()).extracting(WebSource::url)
			.contains("https://www.espn.com/nba/scoreboard/_/date/20261225");
		verify(liveData).retrieve(org.mockito.ArgumentMatchers.any(Query.class));
	}

	@Test
	void langChain4jSearchEngineAdaptsRestResults() {
		WebSearchResults results = this.searchEngine.search(WebSearchRequest.from("spring ai", 3));

		assertThat(results.results()).isEmpty();
		verify(this.searchClient).search("spring ai", 3);
	}

}
