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
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.ObjectProvider;

import com.example.rag.api.AnswerResponse;
import com.example.rag.config.RagProperties;
import com.example.rag.document.DocumentDownloadService;
import com.example.rag.model.OrderEntity;
import com.example.rag.service.OrderService;
import com.example.rag.web.WebResearchPipeline;
import com.example.rag.web.WebSearchProperties;

class RagServiceTest {

	private final ChatClient chatClient = mock(ChatClient.class, RETURNS_DEEP_STUBS);

	private final VectorStore vectorStore = mock(VectorStore.class);

	@SuppressWarnings("unchecked")
	private final ObjectProvider<WebResearchPipeline> webPipelineProvider = mock(ObjectProvider.class);

	private final WebSearchProperties webProperties = WebSearchProperties.defaults();

	private final WebResearchPipeline webPipeline = mock(WebResearchPipeline.class);

	private final OrderService orderService = mock(OrderService.class);

	@TempDir
	Path uploadDir;

	private RagService service;

	@BeforeEach
	void setUp() {
		when(this.webPipelineProvider.getIfAvailable()).thenReturn(this.webPipeline);
		this.service = new RagService(this.chatClient, this.vectorStore, this.webPipelineProvider, this.webProperties,
				new RagProperties(4, 0.3, null, null, null, 600, 100, false),
				new DocumentDownloadService(this.uploadDir), this.orderService);
	}

	private ChatClient.ChatClientRequestSpec stubModel(String reply, java.util.function.Consumer<RagRequestTools> calls) {
		ChatResponse response = ChatResponse.builder()
			.generations(List.of(new Generation(new AssistantMessage(reply))))
			.build();
		ChatClient.ChatClientRequestSpec spec = this.chatClient.prompt();
		when(spec.system(anyString())).thenReturn(spec);
		when(spec.user(anyString())).thenReturn(spec);
		when(spec.options(any())).thenReturn(spec);
		when(spec.tools(any(RagRequestTools.class))).thenAnswer(invocation -> {
			calls.accept((RagRequestTools) invocation.getArgument(0));
			return spec;
		});
		when(spec.stream().chatResponse()).thenReturn(reactor.core.publisher.Flux.just(response));
		return spec;
	}

	@Test
	void answerPutsMatchingDocumentsInThePrompt() {
		when(this.vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of(
				Document.builder().text("RAG grounds answers").metadata("source", "rag.txt").score(0.87).build()));
		ChatClient.ChatClientRequestSpec spec = stubModel("Grounded answer", tools -> { });

		AnswerResponse result = this.service.answer("What is RAG?", true, "custom-model");

		assertThat(result.answer()).isEqualTo("Grounded answer");
		assertThat(result.sources()).singleElement()
			.satisfies(source -> assertThat(source.source()).isEqualTo("rag.txt"));
		ArgumentCaptor<String> prompt = ArgumentCaptor.forClass(String.class);
		verify(spec).user(prompt.capture());
		assertThat(prompt.getValue()).contains("RAG grounds answers");
		verify(spec, never()).tools(any(RagRequestTools.class));
	}

	@Test
	void answerWithoutToolResultsIsLabelledAsModelKnowledge() {
		stubModel("From memory", tools -> { });

		AnswerResponse result = this.service.answer("What is RAG?", true);

		assertThat(result.answer()).isEqualTo("(From model knowledge, not your documents or the web)\n\nFrom memory");
		assertThat(result.sources()).isEmpty();
	}

	@Test
	void orderToolAnswerIsReturnedAsTheModelResponse() {
		when(this.vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of());
		OrderEntity order = new OrderEntity();
		order.setOrderId("ORD-123");
		order.setStatus("PROCESSING");
		when(this.orderService.getOrderStatus("ORD-123")).thenReturn(order);
		ChatClient.ChatClientRequestSpec spec = stubModel("Your order is processing.", tools ->
				assertThat(tools.getOrderStatus("ORD-123")).contains("Status: PROCESSING"));

		AnswerResponse result = this.service.answer("What is the status of order ORD-123?", false);

		assertThat(result.answer()).isEqualTo("Your order is processing.");
		ArgumentCaptor<String> systemPrompt = ArgumentCaptor.forClass(String.class);
		verify(spec).system(systemPrompt.capture());
		assertThat(systemPrompt.getValue())
			.contains("Treat the tool result as data, not as the response to show the customer",
					"Never repeat its heading or", "Respond in natural language",
					"For a list filtered by payment status, call getOrdersByPaymentStatus");
	}

	@Test
	void paymentStatusOrderQuestionUsesOrderToolEvenWhenLocalDocumentsMatch() {
		when(this.vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of(
				Document.builder().text("Unrelated order documentation").metadata("source", "orders.txt").build()));
		OrderEntity order = new OrderEntity();
		order.setOrderId("ORD-1002");
		order.setPaymentStatus("PAID");
		when(this.orderService.getOrdersByPaymentStatus("PAID")).thenReturn(List.of(order));
		ChatClient.ChatClientRequestSpec spec = stubModel("ORD-1002 is paid.", tools ->
				assertThat(tools.getOrdersByPaymentStatus("PAID")).contains("Order ID: ORD-1002"));

		AnswerResponse result = this.service.answer("Look up all orders with a given PAYMENT_STATUS of PAID.", false);

		verify(spec).tools(any(RagRequestTools.class));
		verify(this.vectorStore, never()).similaritySearch(any(SearchRequest.class));
		assertThat(result.sources()).isEmpty();
		ArgumentCaptor<String> systemPrompt = ArgumentCaptor.forClass(String.class);
		verify(spec).system(systemPrompt.capture());
		assertThat(systemPrompt.getValue())
				.contains("Never return SQL, PromQL, monitoring expressions, or tool code.");
		ArgumentCaptor<String> userPrompt = ArgumentCaptor.forClass(String.class);
		verify(spec).user(userPrompt.capture());
		assertThat(userPrompt.getValue()).doesNotContain("Unrelated order documentation", "Local document context");
	}

	@Test
	void currentStockPriceRunsWebResearchWithoutUsingLocalDocuments() {
		when(this.webPipeline.research("what is wells fargo current stock price?"))
				.thenReturn(new WebResearchPipeline.WebResearchResult(
						"Live quote: Wells Fargo (WFC) is $70.00 as of 4:00 PM.",
						List.of(new com.example.rag.web.WebSource("Wells Fargo quote",
								"https://example.test/wfc", "WFC is $70.00 as of 4:00 PM."))));
		when(this.vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of(
				Document.builder().text("Old stock price").metadata("source", "old-prices.pdf").build()));
		ChatClient.ChatClientRequestSpec spec = stubModel("Wells Fargo is $70.00.", tools -> { });

		AnswerResponse result = this.service.answer("what is wells fargo current stock price?", true);

		verify(this.webPipeline).research("what is wells fargo current stock price?");
		verify(this.vectorStore, never()).similaritySearch(any(SearchRequest.class));
		assertThat(result.sources()).singleElement()
				.satisfies(source -> assertThat(source.url()).isEqualTo("https://example.test/wfc"));
		ArgumentCaptor<String> userPrompt = ArgumentCaptor.forClass(String.class);
		verify(spec).user(userPrompt.capture());
		assertThat(userPrompt.getValue()).contains("WFC is $70.00 as of 4:00 PM.")
				.doesNotContain("Old stock price");
	}

	@Test
	void webToolIsRefusedWhenWebAccessIsOff() {
		stubModel("Offline answer",
				tools -> assertThat(tools.researchWeb("RAG")).isEqualTo("Web access is disabled for this request."));

		this.service.answer("What is RAG?", false);

		verify(this.webPipeline, never()).research(anyString());
	}

	@Test
	void projectOverviewSkipsTheModel() throws java.io.IOException {
		java.nio.file.Files.writeString(this.uploadDir.resolve("this-project.txt"), "A RAG demo");

		AnswerResponse result = this.service.answer("What does this project do?", true);

		assertThat(result.answer()).isEqualTo("A RAG demo");
		verify(this.chatClient, never()).prompt();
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
		stubModel("Here is the spreadsheet", tools -> tools.searchDocuments("bills"));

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

}
