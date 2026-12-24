package com.example.rag.rag;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.vectorstore.QuestionAnswerAdvisor;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import com.example.rag.api.AddDocumentResponse;
import com.example.rag.api.AnswerResponse;
import com.example.rag.api.Source;
import com.example.rag.web.WebResearchPipeline;
import com.example.rag.web.WebSearchProperties;
import com.example.rag.web.WebSource;

@Service
public class RagService {

	private static final String OFFLINE_SYSTEM_PROMPT = """
			Internet access is disabled for this question and no internet research results are provided.
			Answer using only the local document context provided below. Never claim to have
			searched the web or cite web pages. If the local context does not contain the answer,
			say "I don't know".
			""";

	private static final String WEB_UNAVAILABLE_SYSTEM_PROMPT = """
			Internet access is enabled for this question, but the web research pipeline returned no results.
			Answer using only the local document context provided below. Never suggest websites to visit,
			never claim to have searched the web, and never cite web pages. If the local context does not
			contain the answer, say "I don't know" and briefly note that live internet research was unavailable.
			""";

	private final ChatClient chatClient;

	private final VectorStore vectorStore;

	private final ObjectProvider<WebResearchPipeline> webPipelineProvider;

	private final WebSearchProperties webProperties;

	public RagService(ChatClient chatClient, VectorStore vectorStore,
			ObjectProvider<WebResearchPipeline> webPipelineProvider, WebSearchProperties webProperties) {
		this.chatClient = chatClient;
		this.vectorStore = vectorStore;
		this.webPipelineProvider = webPipelineProvider;
		this.webProperties = webProperties;
	}

	public AnswerResponse answer(String question) {
		return answer(question, true, null);
	}

	public AnswerResponse answer(String question, boolean webAccess) {
		return answer(question, webAccess, null);
	}

	public AnswerResponse answer(String question, boolean webAccess, String model) {
		if (!StringUtils.hasText(question)) {
			throw new IllegalArgumentException("question must not be blank");
		}

		WebResearchPipeline.WebResearchResult research = webAccess && this.webProperties.enabled()
				? this.webPipelineProvider.getIfAvailable().research(question) : null;
		String promptQuestion = research != null && StringUtils.hasText(research.augmentedQuestion())
				? research.augmentedQuestion() : question;

		ChatClient.ChatClientRequestSpec request = this.chatClient.prompt().user(promptQuestion);
		if (StringUtils.hasText(model)) {
			request = request.options(ChatOptions.builder().model(model.trim()));
		}
		if (research == null) {
			request.system(OFFLINE_SYSTEM_PROMPT);
		}
		else if (research.sources().isEmpty()) {
			request.system(WEB_UNAVAILABLE_SYSTEM_PROMPT);
		}

		ChatResponse response = request.call().chatResponse();

		if (response == null || response.getResult() == null) {
			throw new IllegalStateException("The chat model returned an empty response");
		}

		String answer = Objects.requireNonNullElse(response.getResult().getOutput().getText(), "");
		List<Source> sources = new ArrayList<>(toSources(response));
		Set<String> seenUrls = new HashSet<>();
		if (research != null) {
			for (WebSource webSource : research.sources()) {
				if (seenUrls.add(webSource.url())) {
					sources.add(new Source(webSource.name(), excerpt(webSource.excerpt()), null, webSource.url(), "web"));
				}
			}
		}
		return new AnswerResponse(answer, sources);
	}

	private List<Source> toSources(ChatResponse response) {
		Object value = response.getMetadata().get(QuestionAnswerAdvisor.RETRIEVED_DOCUMENTS);
		if (!(value instanceof List<?> documents)) {
			return List.of();
		}

		return documents.stream()
			.filter(Document.class::isInstance)
			.map(Document.class::cast)
			.map(document -> new Source(sourceName(document), excerpt(document.getText()), document.getScore()))
			.toList();
	}

	private String sourceName(Document document) {
		Object source = document.getMetadata().get("source");
		return source == null ? String.valueOf(document.getId()) : String.valueOf(source);
	}

	private String excerpt(String text) {
		if (text == null) {
			return "";
		}
		String normalized = text.replaceAll("\\s+", " ").trim();
		return normalized.length() <= 240 ? normalized : normalized.substring(0, 240) + "...";
	}

	public AddDocumentResponse addDocument(String source, String text) {
		if (!StringUtils.hasText(source) || !StringUtils.hasText(text)) {
			throw new IllegalArgumentException("source and text must not be blank");
		}

		String id = UUID.randomUUID().toString();
		this.vectorStore.add(List.of(Document.builder()
			.id(id)
			.text(text)
			.metadata("source", source)
			.metadata("kind", "user")
			.build()));

		return new AddDocumentResponse(id, source, text.length());
	}

}
