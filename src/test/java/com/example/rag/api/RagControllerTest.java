package com.example.rag.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.example.rag.rag.RagService;

class RagControllerTest {

	private final RagService ragService = mock(RagService.class);

	private final MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new RagController(this.ragService)).build();

	@Test
	void askEndpointReturnsAnswerWithWebEnabledByDefault() throws Exception {
		when(this.ragService.answer("What is RAG?", true, null, null)).thenReturn(new AnswerResponse("Grounded answer",
				List.of(new Source("rag.txt", "RAG context", 0.9),
						new Source("Spring AI", "Hybrid docs", null, "https://docs.spring.io/spring-ai", "web"))));

		this.mockMvc.perform(post("/api/rag/ask")
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"question\":\"What is RAG?\"}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.answer").value("Grounded answer"))
			.andExpect(jsonPath("$.sources[0].source").value("rag.txt"))
			.andExpect(jsonPath("$.sources[1].type").value("web"))
			.andExpect(jsonPath("$.sources[1].url").value("https://docs.spring.io/spring-ai"));

		verify(this.ragService).answer("What is RAG?", true, null, null);
	}

	@Test
	void askEndpointCanDisableWebAccess() throws Exception {
		when(this.ragService.answer("Local question?", false, null, null))
			.thenReturn(new AnswerResponse("Local answer", List.of()));

		this.mockMvc.perform(post("/api/rag/ask")
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"question\":\"Local question?\",\"webAccess\":false}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.answer").value("Local answer"));

		verify(this.ragService).answer("Local question?", false, null, null);
	}

	@Test
	void streamEndpointWritesEachTokenThenTheFinalResponse() throws Exception {
		when(this.ragService.answer(eq("What is RAG?"), eq(true), isNull(), isNull(), any())).thenAnswer(call -> {
			Consumer<String> onToken = call.getArgument(4);
			onToken.accept("Grounded ");
			onToken.accept("answer");
			return new AnswerResponse("Grounded answer", List.of());
		});

		MvcResult started = this.mockMvc.perform(post("/api/rag/ask/stream")
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"question\":\"What is RAG?\"}"))
			.andExpect(request().asyncStarted())
			.andReturn();
		started.getAsyncResult();

		String body = started.getResponse().getContentAsString();
		assertThat(body.lines()).hasSize(3);
		assertThat(body).contains("\"text\":\"Grounded \"", "\"text\":\"answer\"", "\"type\":\"done\"");
	}

	@Test
	void addDocumentEndpointReturnsStoredDocumentDetails() throws Exception {
		when(this.ragService.addDocument(anyString(), anyString()))
			.thenReturn(new AddDocumentResponse("doc:1", "notes.txt", 12));

		this.mockMvc.perform(post("/api/rag/documents")
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"source\":\"notes.txt\",\"text\":\"Hello world\"}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.id").value("doc:1"))
			.andExpect(jsonPath("$.source").value("notes.txt"))
			.andExpect(jsonPath("$.characters").value(12));
	}

}
