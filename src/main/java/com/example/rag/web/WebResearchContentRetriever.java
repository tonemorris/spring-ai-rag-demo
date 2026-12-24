package com.example.rag.web;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.util.StringUtils;

import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.rag.content.Content;
import dev.langchain4j.rag.content.retriever.ContentRetriever;
import dev.langchain4j.rag.query.Query;
import dev.langchain4j.web.search.WebSearchOrganicResult;
import dev.langchain4j.web.search.WebSearchRequest;
import dev.langchain4j.web.search.WebSearchResults;
import dev.langchain4j.web.search.WebSearchEngine;

/**
 * LangChain4j {@link ContentRetriever} that turns a question into web content:
 * search the internet, then automatically fetch the full text of the top result URLs.
 * URLs are discovered from search results, never supplied by the caller or the model.
 */
public class WebResearchContentRetriever implements ContentRetriever {

	private static final Logger logger = LoggerFactory.getLogger(WebResearchContentRetriever.class);

	private final WebSearchEngine searchEngine;

	private final WebPageFetcher pageFetcher;

	private final WebSearchProperties properties;

	public WebResearchContentRetriever(WebSearchEngine searchEngine, WebPageFetcher pageFetcher,
			WebSearchProperties properties) {
		this.searchEngine = searchEngine;
		this.pageFetcher = pageFetcher;
		this.properties = properties;
	}

	@Override
	public List<Content> retrieve(Query query) {
		if (query == null || !StringUtils.hasText(query.text())) {
			return List.of();
		}
		WebSearchResults results = this.searchEngine.search(
				WebSearchRequest.from(query.text().trim(), this.properties.maxResults()));
		if (results == null || results.results() == null || results.results().isEmpty()) {
			return List.of();
		}

		List<Content> contents = new ArrayList<>();
		Set<String> seenUrls = new HashSet<>();
		int pagesFetched = 0;
		for (WebSearchOrganicResult result : results.results()) {
			if (result.url() == null) {
				continue;
			}
			String url = result.url().toString();
			if (!seenUrls.add(url)) {
				continue;
			}
			String title = StringUtils.hasText(result.title()) ? result.title() : result.url().getHost();
			String body = StringUtils.hasText(result.content()) ? result.content() : result.snippet();
			boolean fullPage = false;

			if (pagesFetched < this.properties.maxPagesToFetch()) {
				pagesFetched++;
				try {
					WebPageFetcher.FetchedPage page = this.pageFetcher.fetch(url);
					if (StringUtils.hasText(page.text())) {
						url = page.url();
						title = StringUtils.hasText(page.title()) ? page.title() : title;
						body = page.text();
						fullPage = true;
					}
				}
				catch (IllegalArgumentException | IllegalStateException ex) {
					logger.debug("Could not fetch {}: {}; falling back to search snippet", url, ex.getMessage());
				}
			}

			if (!StringUtils.hasText(body)) {
				continue;
			}
			Metadata metadata = new Metadata()
				.put("url", url)
				.put("title", title)
				.put("source", title)
				.put("type", "web")
				.put("fullPage", String.valueOf(fullPage));
			String text = "Title: " + title + "\nURL: " + url + "\nContent: " + body;
			contents.add(Content.from(TextSegment.from(text, metadata)));
		}
		return contents;
	}

}
