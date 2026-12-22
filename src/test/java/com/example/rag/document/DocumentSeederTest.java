package com.example.rag.document;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;

import com.example.rag.config.RagProperties;

class DocumentSeederTest {

	@Test
	void loadsClasspathDocumentsIntoVectorStore() throws Exception {
		VectorStore vectorStore = mock(VectorStore.class);
		RagProperties properties = new RagProperties(4, 0.3, List.of("classpath:documents/*.txt"), true);

		new DocumentSeeder(vectorStore, properties).run(null);

		@SuppressWarnings("unchecked")
		ArgumentCaptor<List<String>> deleteCaptor = ArgumentCaptor.forClass(List.class);
		verify(vectorStore).delete(deleteCaptor.capture());
		assertThat(deleteCaptor.getValue())
			.containsExactlyInAnyOrder("seed:rag.txt", "seed:spring-ai.txt", "seed:this-project.txt");

		@SuppressWarnings("unchecked")
		ArgumentCaptor<List<Document>> addCaptor = ArgumentCaptor.forClass(List.class);
		verify(vectorStore).add(addCaptor.capture());

		assertThat(addCaptor.getValue())
			.extracting(Document::getId)
			.containsExactlyInAnyOrder("seed:rag.txt", "seed:spring-ai.txt", "seed:this-project.txt");
		assertThat(addCaptor.getValue()).allSatisfy(document -> {
			assertThat(document.getText()).isNotBlank();
			assertThat(document.getMetadata()).containsEntry("kind", "seed");
			assertThat(document.getMetadata().get("source")).isEqualTo(document.getId().substring(5));
		});
	}

}
