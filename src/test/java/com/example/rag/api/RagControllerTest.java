package com.example.rag.api;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.example.rag.rag.RagService;
import com.fasterxml.jackson.databind.ObjectMapper;

class RagControllerTest {

	private final RagService ragService = mock(RagService.class);

	private final MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new RagController(this.ragService)).build();

	private final ObjectMapper objectMapper = new ObjectMapper();

	@Test
	void askEndpointReturnsAnswer() throws Exception {
		when(this.ragService.answer("What is RAG?"))
			.thenReturn(new AnswerResponse("Grounded answer", List.of(new Source("rag.txt", "RAG context", 0.9))));

		this.mockMvc.perform(post("/api/rag/ask")
			.contentType(MediaType.APPLICATION_JSON)
			.content(this.objectMapper.writeValueAsString(new AnswerRequest("What is RAG?"))))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.answer").value("Grounded answer"))
			.andExpect(jsonPath("$.sources[0].source").value("rag.txt"));

		verify(this.ragService).answer("What is RAG?");
	}

	@Test
	void addDocumentEndpointReturnsStoredDocumentDetails() throws Exception {
		when(this.ragService.addDocument(anyString(), anyString()))
			.thenReturn(new AddDocumentResponse("doc:1", "notes.txt", 12));

		this.mockMvc.perform(post("/api/rag/documents")
			.contentType(MediaType.APPLICATION_JSON)
			.content(this.objectMapper.writeValueAsString(new AddDocumentRequest("notes.txt", "Hello world"))))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.id").value("doc:1"))
			.andExpect(jsonPath("$.source").value("notes.txt"))
			.andExpect(jsonPath("$.characters").value(12));
	}

}
