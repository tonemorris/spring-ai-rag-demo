package com.example.rag.rag;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Answers.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.vectorstore.QuestionAnswerAdvisor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;

import com.example.rag.api.AnswerResponse;

class RagServiceTest {

	private final ChatClient chatClient = mock(ChatClient.class, RETURNS_DEEP_STUBS);

	private final VectorStore vectorStore = mock(VectorStore.class);

	private final RagService service = new RagService(this.chatClient, this.vectorStore);

	@Test
	void answerReturnsModelAnswerAndRetrievedSources() {
		Document document = Document.builder()
			.id("seed:rag.txt")
			.text("RAG grounds answers in retrieved documents")
			.metadata("source", "rag.txt")
			.score(0.87)
			.build();
		ChatResponse response = ChatResponse.builder()
			.generations(List.of(new Generation(new AssistantMessage("Grounded answer"))))
			.metadata(QuestionAnswerAdvisor.RETRIEVED_DOCUMENTS, List.of(document))
			.build();

		when(this.chatClient.prompt().user("What is RAG?").call().chatResponse()).thenReturn(response);

		AnswerResponse result = this.service.answer("What is RAG?");

		assertThat(result.answer()).isEqualTo("Grounded answer");
		assertThat(result.sources()).singleElement().satisfies(source -> {
			assertThat(source.source()).isEqualTo("rag.txt");
			assertThat(source.excerpt()).isEqualTo("RAG grounds answers in retrieved documents");
			assertThat(source.score()).isEqualTo(0.87);
		});
	}

	@Test
	void answerRejectsBlankQuestion() {
		assertThatThrownBy(() -> this.service.answer("  ")).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void addDocumentWritesMetadataAndReturnsId() {
		var result = this.service.addDocument("notes.txt", "Spring Boot makes RAG demos simple");

		assertThat(result.source()).isEqualTo("notes.txt");
		assertThat(result.characters()).isEqualTo(34);
		assertThat(result.id()).matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");

		@SuppressWarnings("unchecked")
		ArgumentCaptor<List<Document>> captor = ArgumentCaptor.forClass(List.class);
		verify(this.vectorStore).add(captor.capture());
		assertThat(captor.getValue()).singleElement().satisfies(document -> {
			assertThat(document.getText()).isEqualTo("Spring Boot makes RAG demos simple");
			assertThat(document.getMetadata()).containsEntry("source", "notes.txt").containsEntry("kind", "user");
		});
	}

}
