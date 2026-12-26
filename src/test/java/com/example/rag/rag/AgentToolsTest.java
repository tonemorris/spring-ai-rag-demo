package com.example.rag.rag;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;

class AgentToolsTest {

	@Test
	void recordsSourcesOnceAndStopsAtTheLimit() {
		Document document = Document.builder().text("RAG notes").metadata("source", "rag.txt").build();
		AgentTools tools = new AgentTools(query -> List.of(document), query -> null);

		for (int i = 0; i < AgentTools.MAX_CALLS; i++) {
			assertThat(tools.searchDocuments("RAG")).contains("rag.txt");
		}

		assertThat(tools.searchDocuments("RAG")).startsWith("Search limit reached");
		assertThat(tools.documents()).containsExactly(document);
	}

}
