package com.example.rag.web;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import org.springframework.util.StringUtils;

import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.invocation.InvocationContext;
import dev.langchain4j.model.input.PromptTemplate;
import dev.langchain4j.rag.AugmentationRequest;
import dev.langchain4j.rag.AugmentationResult;
import dev.langchain4j.rag.DefaultRetrievalAugmentor;
import dev.langchain4j.rag.RetrievalAugmentor;
import dev.langchain4j.rag.content.Content;
import dev.langchain4j.rag.content.injector.DefaultContentInjector;
import dev.langchain4j.rag.content.retriever.ContentRetriever;
import dev.langchain4j.rag.query.router.DefaultQueryRouter;
import dev.langchain4j.web.search.WebSearchEngine;

/**
 * LangChain4j RAG pipeline for the web leg of hybrid search:
 * query -> search -> automatic page fetch -> content injection.
 * The caller only supplies a question; all URLs are discovered by the pipeline.
 */
public class WebResearchPipeline {

	private static final PromptTemplate WEB_INJECTION_TEMPLATE = PromptTemplate.from("""
			{{userMessage}}

			Internet research results (gathered automatically for this question):
			{{contents}}
			""");

	private final RetrievalAugmentor augmentor;

	private final WebSearchProperties properties;

	private final WebPageFetcher pageFetcher;

	public WebResearchPipeline(WebSearchEngine searchEngine, WebPageFetcher pageFetcher,
			WebSearchProperties properties) {
		this(searchEngine, pageFetcher, null, properties);
	}

	public WebResearchPipeline(WebSearchEngine searchEngine, WebPageFetcher pageFetcher,
			ContentRetriever liveDataRetriever, WebSearchProperties properties) {
		this.properties = properties;
		this.pageFetcher = pageFetcher;
		List<ContentRetriever> retrievers = new ArrayList<>();
		if (liveDataRetriever != null) {
			retrievers.add(liveDataRetriever);
		}
		retrievers.add(new WebResearchContentRetriever(searchEngine, pageFetcher, properties));
		this.augmentor = DefaultRetrievalAugmentor.builder()
			.queryRouter(new DefaultQueryRouter(retrievers))
			.contentInjector(DefaultContentInjector.builder()
				.promptTemplate(WEB_INJECTION_TEMPLATE)
				.metadataKeysToInclude(List.of("url", "title"))
				.build())
			.build();
	}

	/** Reads one page that the user linked to. Throws a RuntimeException if it cannot be fetched. */
	public WebPageFetcher.FetchedPage readPage(String url) {
		return this.pageFetcher.fetch(url);
	}

	public WebResearchResult research(String question) {
		if (!StringUtils.hasText(question) || !this.properties.enabled()) {
			return WebResearchResult.empty();
		}
		UserMessage userMessage = UserMessage.from(question);
		InvocationContext invocationContext = InvocationContext.builder()
			.invocationId(UUID.randomUUID())
			.interfaceName("WebResearchPipeline")
			.methodName("research")
			.methodArguments(List.of(question))
			.userMessage(userMessage)
			.timestampNow()
			.build();
		AugmentationResult result = this.augmentor.augment(new AugmentationRequest(userMessage,
				dev.langchain4j.rag.query.Metadata.builder()
					.chatMessage(userMessage)
					.invocationContext(invocationContext)
					.build()));

		String augmentedQuestion = result.chatMessage() instanceof UserMessage message
				? message.singleText() : question;
		List<WebSource> sources = result.contents().stream()
			.map(WebResearchPipeline::toWebSource)
			.filter(Objects::nonNull)
			.toList();
		return new WebResearchResult(augmentedQuestion, sources);
	}

	private static WebSource toWebSource(Content content) {
		Metadata metadata = content.textSegment().metadata();
		String url = metadata.getString("url");
		if (!StringUtils.hasText(url)) {
			return null;
		}
		String title = metadata.getString("title");
		return new WebSource(StringUtils.hasText(title) ? title : url, url, content.textSegment().text());
	}

	public record WebResearchResult(String augmentedQuestion, List<WebSource> sources) {

		public static WebResearchResult empty() {
			return new WebResearchResult(null, List.of());
		}

	}

}
