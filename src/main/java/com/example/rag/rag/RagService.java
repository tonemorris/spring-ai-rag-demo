package com.example.rag.rag;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.vectorstore.QuestionAnswerAdvisor;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import com.example.rag.api.AddDocumentResponse;
import com.example.rag.api.AnswerResponse;
import com.example.rag.api.Source;

@Service
public class RagService {

	private final ChatClient chatClient;

	private final VectorStore vectorStore;

	public RagService(ChatClient chatClient, VectorStore vectorStore) {
		this.chatClient = chatClient;
		this.vectorStore = vectorStore;
	}

	public AnswerResponse answer(String question) {
		if (!StringUtils.hasText(question)) {
			throw new IllegalArgumentException("question must not be blank");
		}

		ChatResponse response = this.chatClient.prompt()
			.user(question)
			.call()
			.chatResponse();

		if (response == null || response.getResult() == null) {
			throw new IllegalStateException("The chat model returned an empty response");
		}

		String answer = Objects.requireNonNullElse(response.getResult().getOutput().getText(), "");
		return new AnswerResponse(answer, toSources(response));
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
