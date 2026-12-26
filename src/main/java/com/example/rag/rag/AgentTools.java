package com.example.rag.rag;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import com.example.rag.web.WebResearchPipeline.WebResearchResult;

/** The tools the model may call for one question. Records what they found so it can be cited. */
class AgentTools {

	static final int MAX_CALLS = 5;

	private static final Logger logger = LoggerFactory.getLogger(AgentTools.class);

	private final Function<String, List<Document>> documentSearch;

	private final Function<String, WebResearchResult> webSearch;

	private final List<Document> documents = new ArrayList<>();

	private final List<WebResearchResult> research = new ArrayList<>();

	private int calls;

	AgentTools(Function<String, List<Document>> documentSearch, Function<String, WebResearchResult> webSearch) {
		this.documentSearch = documentSearch;
		this.webSearch = webSearch;
	}

	@Tool(description = "Search the user's own documents and uploads. Try this first.")
	synchronized String searchDocuments(@ToolParam(description = "What to look for") String query) {
		if (!allow("searchDocuments", query)) {
			return "Search limit reached. Answer with what you have.";
		}
		List<Document> found = this.documentSearch.apply(query);
		for (Document document : found) {
			if (this.documents.stream().noneMatch(known -> known.getId().equals(document.getId()))) {
				this.documents.add(document);
			}
		}
		if (found.isEmpty()) {
			return "No matching documents.";
		}
		return found.stream()
			.map(document -> "[" + document.getMetadata().get("source") + "]\n" + document.getText())
			.collect(Collectors.joining("\n\n"));
	}

	@Tool(description = "Search the internet. Use for current events or when the documents do not answer.")
	synchronized String searchWeb(@ToolParam(description = "Web search query") String query) {
		if (!allow("searchWeb", query)) {
			return "Search limit reached. Answer with what you have.";
		}
		WebResearchResult result = this.webSearch.apply(query);
		if (result == null || result.sources().isEmpty()) {
			return "No web results are available.";
		}
		this.research.add(result);
		return result.augmentedQuestion();
	}

	private boolean allow(String tool, String query) {
		if (++this.calls > MAX_CALLS) {
			return false;
		}
		logger.info("Agent called {}: {}", tool, query);
		return true;
	}

	synchronized List<Document> documents() {
		return List.copyOf(this.documents);
	}

	synchronized List<WebResearchResult> research() {
		return List.copyOf(this.research);
	}

}
