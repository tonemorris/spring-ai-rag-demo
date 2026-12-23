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
	void loadsClasspathTextAndPdfDocumentsIntoVectorStore() throws Exception {
		VectorStore vectorStore = mock(VectorStore.class);
		RagProperties properties = new RagProperties(4, 0.3, List.of("classpath:documents/*.txt"),
				List.of("classpath:documents/*.pdf"), true);

		new DocumentSeeder(vectorStore, properties).run(null);

		String ragId = DocumentSeeder.seedId("rag.txt", null);
		String springAiId = DocumentSeeder.seedId("spring-ai.txt", null);
		String thisProjectId = DocumentSeeder.seedId("this-project.txt", null);
		String pdfId = DocumentSeeder.seedId("pdf-loading.pdf", 1);

		@SuppressWarnings("unchecked")
		ArgumentCaptor<List<String>> deleteCaptor = ArgumentCaptor.forClass(List.class);
		verify(vectorStore).delete(deleteCaptor.capture());
		assertThat(deleteCaptor.getValue()).containsExactlyInAnyOrder(ragId, springAiId, thisProjectId, pdfId);

		@SuppressWarnings("unchecked")
		ArgumentCaptor<List<Document>> addCaptor = ArgumentCaptor.forClass(List.class);
		verify(vectorStore).add(addCaptor.capture());

		assertThat(addCaptor.getValue())
			.extracting(Document::getId)
			.containsExactlyInAnyOrder(ragId, springAiId, thisProjectId, pdfId);
		assertThat(addCaptor.getValue()).allSatisfy(document -> {
			assertThat(document.getText()).isNotBlank();
			assertThat(document.getMetadata()).containsEntry("kind", "seed");
			assertThat(document.getMetadata().get("source"))
				.isIn("rag.txt", "spring-ai.txt", "this-project.txt", "pdf-loading.pdf");
			assertThat(document.getId())
				.isEqualTo(DocumentSeeder.seedId(String.valueOf(document.getMetadata().get("source")),
						(Integer) document.getMetadata().get("page_number")));
		});

		assertThat(addCaptor.getValue())
			.filteredOn(document -> "pdf-loading.pdf".equals(document.getMetadata().get("source")))
			.singleElement()
			.satisfies(document -> {
				assertThat(document.getMetadata()).containsEntry("type", "pdf").containsEntry("page_number", 1);
				assertThat(document.getText()).contains("PDF");
			});
	}

}
