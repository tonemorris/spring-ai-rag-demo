package com.example.rag.rag;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Answers.RETURNS_DEEP_STUBS;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.ObjectProvider;

import com.example.rag.api.AnswerResponse;
import com.example.rag.config.RagProperties;
import com.example.rag.web.WebResearchPipeline;
import com.example.rag.web.WebSearchProperties;
import com.example.rag.web.WebSource;

class RagServiceTest {

	private final ChatClient chatClient = mock(ChatClient.class, RETURNS_DEEP_STUBS);

	private final VectorStore vectorStore = mock(VectorStore.class);

	@SuppressWarnings("unchecked")
	private final ObjectProvider<WebResearchPipeline> webPipelineProvider = mock(ObjectProvider.class);

	private final WebSearchProperties webProperties = WebSearchProperties.defaults();

	private final WebResearchPipeline webPipeline = mock(WebResearchPipeline.class);

	private RagService service;

	@BeforeEach
	void setUp() {
		when(this.webPipelineProvider.getIfAvailable()).thenReturn(this.webPipeline);
		this.service = new RagService(this.chatClient, this.vectorStore, this.webPipelineProvider, this.webProperties,
				new RagProperties(4, 0.3, null, null, null, 600, 100, false));
	}

	@Test
	@SuppressWarnings("unchecked")
	void answerReturnsModelAnswerVectorSourcesAndWebSources() {
		Document document = Document.builder()
			.id("seed:rag.txt")
			.text("RAG grounds answers in retrieved documents")
			.metadata("source", "rag.txt")
			.score(0.87)
			.build();
		ChatResponse response = ChatResponse.builder()
			.generations(List.of(new Generation(new AssistantMessage("Hybrid answer"))))
			.build();
		when(this.webPipeline.research("What is RAG?")).thenReturn(new WebResearchPipeline.WebResearchResult(
				"What is RAG?\n\nInternet research results:\nSpring AI docs",
				List.of(new WebSource("Spring AI", "https://docs.spring.io/spring-ai", "Current Spring AI docs"))));

		when(this.vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of(document));

		ChatClient.ChatClientRequestSpec spec = this.chatClient.prompt();
		when(spec.system(anyString())).thenReturn(spec);
		when(spec.user(anyString())).thenReturn(spec);
		when(spec.call().chatResponse()).thenReturn(response);

		AnswerResponse result = this.service.answer("What is RAG?", true);

		assertThat(result.answer()).isEqualTo("Hybrid answer");
		assertThat(result.sources()).hasSize(2);
		assertThat(result.sources().get(0)).satisfies(source -> {
			assertThat(source.source()).isEqualTo("rag.txt");
			assertThat(source.excerpt()).isEqualTo("RAG grounds answers in retrieved documents");
			assertThat(source.score()).isEqualTo(0.87);
			assertThat(source.type()).isEqualTo("document");
			assertThat(source.url()).isNull();
		});
		assertThat(result.sources().get(1)).satisfies(source -> {
			assertThat(source.source()).isEqualTo("Spring AI");
			assertThat(source.url()).isEqualTo("https://docs.spring.io/spring-ai");
			assertThat(source.excerpt()).isEqualTo("Current Spring AI docs");
			assertThat(source.score()).isNull();
			assertThat(source.type()).isEqualTo("web");
		});
		ArgumentCaptor<SearchRequest> search = ArgumentCaptor.forClass(SearchRequest.class);
		verify(this.vectorStore).similaritySearch(search.capture());
		assertThat(search.getValue().getQuery()).isEqualTo("What is RAG?");

		ArgumentCaptor<String> prompt = ArgumentCaptor.forClass(String.class);
		verify(spec).user(prompt.capture());
		assertThat(prompt.getValue()).contains("RAG grounds answers in retrieved documents",
				"Internet research results:\nSpring AI docs");
		verify(this.webPipeline).research("What is RAG?");
	}

	@Test
	void answerWithoutWebAccessSkipsPipelineAndSetsOfflinePrompt() {
		ChatResponse response = ChatResponse.builder()
			.generations(List.of(new Generation(new AssistantMessage("Local answer"))))
			.build();
		ChatClient.ChatClientRequestSpec spec = this.chatClient.prompt();
		when(spec.user(anyString())).thenReturn(spec);
		when(spec.system(anyString())).thenReturn(spec);
		when(spec.call().chatResponse()).thenReturn(response);

		AnswerResponse result = this.service.answer("Local question?", false);

		assertThat(result.answer()).isEqualTo("Local answer");
		assertThat(result.sources()).isEmpty();
		verify(spec).user("Local document context:\n\n\nQuestion:\nLocal question?");
		verify(spec).system(anyString());
		verify(this.webPipelineProvider, never()).getIfAvailable();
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
