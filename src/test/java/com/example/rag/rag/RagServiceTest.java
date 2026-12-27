package com.example.rag.rag;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Answers.RETURNS_DEEP_STUBS;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.ObjectProvider;

import com.example.rag.api.AnswerResponse;
import com.example.rag.config.RagProperties;
import com.example.rag.document.DocumentDownloadService;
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

	@TempDir
	Path uploadDir;

	private RagService service;

	@BeforeEach
	void setUp() {
		when(this.webPipelineProvider.getIfAvailable()).thenReturn(this.webPipeline);
		this.service = new RagService(this.chatClient, this.vectorStore, this.webPipelineProvider, this.webProperties,
				new RagProperties(4, 0.3, null, null, null, 600, 100, false),
				new DocumentDownloadService(this.uploadDir));
	}

	@Test
	void answerPrefersLocalDocumentsAndSkipsWebResearch() {
		Document document = Document.builder()
			.id("seed:rag.txt")
			.text("RAG grounds answers in retrieved documents")
			.metadata("source", "rag.txt")
			.score(0.87)
			.build();
		when(this.vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of(document));
		ChatResponse response = ChatResponse.builder()
			.generations(List.of(new Generation(new AssistantMessage("Hybrid answer"))))
			.build();

		ChatClient.ChatClientRequestSpec spec = this.chatClient.prompt();
		when(spec.system(anyString())).thenReturn(spec);
		when(spec.user(anyString())).thenReturn(spec);
		when(spec.options(any())).thenReturn(spec);
		when(spec.stream().chatResponse()).thenReturn(reactor.core.publisher.Flux.just(response));

		AnswerResponse result = this.service.answer("What is RAG?", true, "custom-model");

		assertThat(result.answer()).isEqualTo("Hybrid answer");
		assertThat(result.sources()).hasSize(1);
		assertThat(result.sources().get(0)).satisfies(source -> {
			assertThat(source.source()).isEqualTo("rag.txt");
			assertThat(source.excerpt()).isEqualTo("RAG grounds answers in retrieved documents");
			assertThat(source.score()).isEqualTo(0.87);
			assertThat(source.type()).isEqualTo("document");
			assertThat(source.url()).isNull();
		});
		ArgumentCaptor<String> prompt = ArgumentCaptor.forClass(String.class);
		verify(spec).user(prompt.capture());
		assertThat(prompt.getValue()).contains("RAG grounds answers in retrieved documents", "Question:\nWhat is RAG?")
			.doesNotContain("Internet research results");
		ArgumentCaptor<String> system = ArgumentCaptor.forClass(String.class);
		verify(spec).system(system.capture());
		assertThat(system.getValue().replaceAll("\\s+", " ")).contains(
				"Never say \"I don't know\" when a relevant passage contains the answer");
		verify(spec).options(argThat((ChatOptions.Builder<?> options) ->
				"custom-model".equals(options.build().getModel())));
		ArgumentCaptor<SearchRequest> searchRequest = ArgumentCaptor.forClass(SearchRequest.class);
		verify(this.vectorStore).similaritySearch(searchRequest.capture());
		assertThat(searchRequest.getValue().getQuery()).isEqualTo("What is RAG?");
		verify(this.webPipelineProvider, never()).getIfAvailable();
	}

	@Test
	void projectQuestionsUseTheProjectDescription() throws java.io.IOException {
		java.nio.file.Files.writeString(this.uploadDir.resolve("this-project.txt"), "A RAG demo");
		when(this.vectorStore.similaritySearch(any(SearchRequest.class)))
			.thenReturn(List.of(Document.builder().text("Unrelated").metadata("source", "springAI.pdf").build()));
		ChatResponse response = ChatResponse.builder()
			.generations(List.of(new Generation(new AssistantMessage("Project answer"))))
			.build();
		ChatClient.ChatClientRequestSpec spec = this.chatClient.prompt();
		when(spec.system(anyString())).thenReturn(spec);
		when(spec.user(anyString())).thenReturn(spec);
		when(spec.stream().chatResponse()).thenReturn(reactor.core.publisher.Flux.just(response));

		AnswerResponse result = this.service.answer("What does this project do in 500 words?", true);

		assertThat(result.sources()).singleElement()
			.satisfies(source -> assertThat(source.source()).isEqualTo("this-project.txt"));
	}

	@Test
	void answerUsesWebOnlyWhenLocalSearchFindsNoDocuments() {
		when(this.vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of());
		when(this.webPipeline.research("What is RAG?")).thenReturn(new WebResearchPipeline.WebResearchResult(
				"What is RAG?\n\nInternet research results:\nRAG reference",
				List.of(new WebSource("RAG reference", "https://example.com/rag", "RAG definition"))));
		ChatResponse response = ChatResponse.builder()
			.generations(List.of(new Generation(new AssistantMessage("Web answer"))))
			.build();
		ChatClient.ChatClientRequestSpec spec = this.chatClient.prompt();
		when(spec.system(anyString())).thenReturn(spec);
		when(spec.user(anyString())).thenReturn(spec);
		when(spec.stream().chatResponse()).thenReturn(reactor.core.publisher.Flux.just(response));

		AnswerResponse result = this.service.answer("What is RAG?", true);

		assertThat(result.answer()).isEqualTo("Web answer");
		assertThat(result.sources()).singleElement().satisfies(source -> {
			assertThat(source.source()).isEqualTo("RAG reference");
			assertThat(source.type()).isEqualTo("web");
			assertThat(source.url()).isEqualTo("https://example.com/rag");
		});
		verify(this.webPipeline).research("What is RAG?");
		verify(spec).user(argThat((String sent) -> sent.startsWith("Current date and time: ")
				&& sent.endsWith("What is RAG?\n\nInternet research results:\nRAG reference")));
	}

	@Test
	void answerAllowsModelKnowledgeWhenLocalAndWebRetrievalFindNothing() {
		when(this.vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of());
		when(this.webPipeline.research("What is RAG?"))
			.thenReturn(WebResearchPipeline.WebResearchResult.empty());
		ChatResponse response = ChatResponse.builder()
			.generations(List.of(new Generation(new AssistantMessage("RAG is retrieval-augmented generation."))))
			.build();
		ChatClient.ChatClientRequestSpec spec = this.chatClient.prompt();
		when(spec.system(anyString())).thenReturn(spec);
		when(spec.user(anyString())).thenReturn(spec);
		when(spec.stream().chatResponse()).thenReturn(reactor.core.publisher.Flux.just(response));

		AnswerResponse result = this.service.answer("What is RAG?", true);

		assertThat(result.answer()).isEqualTo(
				"(From model knowledge, not your documents or the web)\n\nRAG is retrieval-augmented generation.");
		assertThat(result.sources()).isEmpty();
		ArgumentCaptor<String> system = ArgumentCaptor.forClass(String.class);
		verify(spec).system(system.capture());
		assertThat(system.getValue().replaceAll("\\s+", " "))
			.contains("answer from your pretrained knowledge when possible",
					"clearly state that it was not verified by web research");
		verify(this.webPipeline).research("What is RAG?");
	}

	@Test
	void answerWithoutWebAccessSkipsPipelineAndSetsOfflinePrompt() {
		Document document = Document.builder()
			.id("seed:local.txt")
			.text("Only local content")
			.metadata("source", "local.txt")
			.build();
		when(this.vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of(document));
		ChatResponse response = ChatResponse.builder()
			.generations(List.of(new Generation(new AssistantMessage("Local answer"))))
			.build();
		ChatClient.ChatClientRequestSpec spec = this.chatClient.prompt();
		when(spec.user(anyString())).thenReturn(spec);
		when(spec.system(anyString())).thenReturn(spec);
		when(spec.stream().chatResponse()).thenReturn(reactor.core.publisher.Flux.just(response));

		AnswerResponse result = this.service.answer("Local question?", false);

		assertThat(result.answer()).isEqualTo("Local answer");
		assertThat(result.sources()).singleElement().satisfies(source ->
				assertThat(source.source()).isEqualTo("local.txt"));
		verify(spec).user(argThat((String sent) -> sent.startsWith("Current date and time: ")
				&& sent.endsWith("Local document context:\n[local.txt]\nOnly local content\n\nQuestion:\nLocal question?")));
		ArgumentCaptor<String> system = ArgumentCaptor.forClass(String.class);
		verify(spec).system(system.capture());
		assertThat(system.getValue()).contains("Internet access is disabled");
		verify(this.webPipelineProvider, never()).getIfAvailable();
	}


	@Test
	void answerOffersSpreadsheetDownloadWhenAsked() throws Exception {
		String spreadsheet = "bills.xlsx";
		java.nio.file.Files.write(this.uploadDir.resolve(spreadsheet), "a,b\n1,2\n".getBytes());
		Document document = Document.builder()
			.id("seed:bills.xlsx")
			.text("January electricity bill")
			.metadata("source", spreadsheet)
			.build();
		when(this.vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of(document));
		ChatResponse response = ChatResponse.builder()
			.generations(List.of(new Generation(new AssistantMessage("Here is the spreadsheet"))))
			.build();
		ChatClient.ChatClientRequestSpec spec = this.chatClient.prompt();
		when(spec.system(anyString())).thenReturn(spec);
		when(spec.user(anyString())).thenReturn(spec);
		when(spec.stream().chatResponse()).thenReturn(reactor.core.publisher.Flux.just(response));

		AnswerResponse result = this.service.answer("Download bills.xlsx", false);

		assertThat(result.downloads()).singleElement().satisfies(download -> {
			assertThat(download.source()).isEqualTo(spreadsheet);
			assertThat(download.url()).isEqualTo("/api/rag/documents/bills.xlsx/download");
			assertThat(download.type()).isEqualTo("spreadsheet");
		});
		assertThat(result.sources()).singleElement().satisfies(source ->
				assertThat(source.downloadUrl()).isEqualTo("/api/rag/documents/bills.xlsx/download"));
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

@Test
	void unreadableLinkIsReportedWithoutAskingTheModel() {
		when(this.webPipeline.readPage("https://example.com/list?a=1&b=2"))
			.thenThrow(new IllegalStateException("HTTP 403"));

		AnswerResponse result = this.service.answer("Which is best at https://example.com/list?a=1&b=2?", true);

		assertThat(result.answer()).startsWith("I couldn't read: https://example.com/list?a=1&b=2.");
		assertThat(result.sources()).isEmpty();
		verify(this.chatClient, never()).prompt();
	}

	@Test
	void linkedPageIsReadAndCited() {
		when(this.webPipeline.readPage("https://example.com/a")).thenReturn(
				new com.example.rag.web.WebPageFetcher.FetchedPage("https://example.com/a", "Article",
						"Page text. ".repeat(40)));
		ChatResponse response = ChatResponse.builder()
			.generations(List.of(new Generation(new AssistantMessage("From the page"))))
			.build();
		ChatClient.ChatClientRequestSpec spec = this.chatClient.prompt();
		when(spec.system(anyString())).thenReturn(spec);
		when(spec.user(anyString())).thenReturn(spec);
		when(spec.stream().chatResponse()).thenReturn(reactor.core.publisher.Flux.just(response));

		AnswerResponse result = this.service.answer("Summarize https://example.com/a.", true);

		assertThat(result.answer()).isEqualTo("From the page");
		assertThat(result.sources()).singleElement()
			.satisfies(source -> assertThat(source.url()).isEqualTo("https://example.com/a"));
	}

}
