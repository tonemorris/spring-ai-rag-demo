package com.example.rag.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;

class PrefixedEmbeddingModelTest {

	private final EmbeddingModel delegate = mock(EmbeddingModel.class);

	private final PrefixedEmbeddingModel model = new PrefixedEmbeddingModel(this.delegate);

	@Test
	void prefixesQuestions() {
		this.model.embed("What is RAG?");

		verify(this.delegate).embed("search_query: What is RAG?");
	}

	@Test
	void prefixesDocumentsWithoutChangingTheirText() {
		Document document = new Document("RAG grounds answers");
		when(this.delegate.getEmbeddingContent(document)).thenReturn(document.getText());

		assertThat(this.model.getEmbeddingContent(document)).isEqualTo("search_document: RAG grounds answers");
		assertThat(document.getText()).isEqualTo("RAG grounds answers");
	}

}
