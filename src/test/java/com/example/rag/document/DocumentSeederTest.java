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
	void loadsClasspathTextPdfAndExcelDocumentsIntoVectorStore() throws Exception {
		VectorStore vectorStore = mock(VectorStore.class);
		RagProperties properties = new RagProperties(4, 0.3, List.of("classpath:documents/rag.txt", "classpath:documents/spring-ai.txt", "classpath:documents/this-project.txt"),
				List.of("classpath:documents/pdf-loading.pdf"), List.of("classpath:documents/monthly-bills.xlsx"), 600, 100, true);

		new DocumentSeeder(vectorStore, properties).run(null);

		String ragParent = DocumentSeeder.seedId("rag.txt", null, null);
		String springAiParent = DocumentSeeder.seedId("spring-ai.txt", null, null);
		String thisProjectParent = DocumentSeeder.seedId("this-project.txt", null, null);
		String pdfParent = DocumentSeeder.seedId("pdf-loading.pdf", "page", 1);
		String excelParent = DocumentSeeder.seedId("monthly-bills.xlsx", "part", 1);
		String ragId = DocumentSeeder.chunkSeedId(ragParent, 0);
		String springAiId = DocumentSeeder.chunkSeedId(springAiParent, 0);
		String thisProjectId = DocumentSeeder.chunkSeedId(thisProjectParent, 0);
		String pdfId = DocumentSeeder.chunkSeedId(pdfParent, 0);
		String excelId = DocumentSeeder.chunkSeedId(excelParent, 0);

		@SuppressWarnings("unchecked")
		ArgumentCaptor<List<String>> deleteCaptor = ArgumentCaptor.forClass(List.class);
		verify(vectorStore).delete(deleteCaptor.capture());
		assertThat(deleteCaptor.getValue()).containsExactlyInAnyOrder(ragParent, springAiParent, thisProjectParent,
				pdfParent, excelParent, ragId, springAiId, thisProjectId, pdfId, excelId);

		@SuppressWarnings("unchecked")
		ArgumentCaptor<List<Document>> addCaptor = ArgumentCaptor.forClass(List.class);
		verify(vectorStore).add(addCaptor.capture());

		assertThat(addCaptor.getValue())
			.extracting(Document::getId)
			.containsExactlyInAnyOrder(ragId, springAiId, thisProjectId, pdfId, excelId);
		assertThat(addCaptor.getValue()).allSatisfy(document -> {
			assertThat(document.getText()).isNotBlank();
			assertThat(document.getMetadata()).containsEntry("kind", "seed")
				.containsEntry("chunk_index", 0)
				.containsEntry("total_chunks", 1)
				.containsEntry("parent_document_id",
						DocumentSeeder.seedId(String.valueOf(document.getMetadata().get("source")),
								document.getMetadata().containsKey("page_number") ? "page"
										: document.getMetadata().containsKey("part_number") ? "part" : null,
								document.getMetadata().containsKey("page_number")
										? (Integer) document.getMetadata().get("page_number")
										: document.getMetadata().containsKey("part_number")
												? (Integer) document.getMetadata().get("part_number") : null));
			assertThat(document.getMetadata().get("source")).isIn("rag.txt", "spring-ai.txt", "this-project.txt",
					"pdf-loading.pdf", "monthly-bills.xlsx");
		});

		assertThat(addCaptor.getValue())
			.filteredOn(document -> "pdf-loading.pdf".equals(document.getMetadata().get("source")))
			.singleElement()
			.satisfies(document -> {
				assertThat(document.getMetadata()).containsEntry("type", "pdf").containsEntry("page_number", 1);
				assertThat(document.getText()).contains("PDF");
			});

		assertThat(addCaptor.getValue())
			.filteredOn(document -> "monthly-bills.xlsx".equals(document.getMetadata().get("source")))
			.singleElement()
			.satisfies(document -> {
				assertThat(document.getMetadata()).containsEntry("type", "excel").containsEntry("part_number", 1);
				assertThat(document.getText()).contains("Electricity");
				assertThat(document.getText()).contains("January");
			});
	}

	@Test
	void splitsLongDocumentsIntoChunksWithOverlapAndDeterministicIds() throws Exception {
		VectorStore vectorStore = mock(VectorStore.class);
		RagProperties properties = new RagProperties(4, 0.3, List.of("classpath:chunking/long-doc.txt"),
				List.of(), List.of(), 60, 10, true);

		new DocumentSeeder(vectorStore, properties).run(null);

		@SuppressWarnings("unchecked")
		ArgumentCaptor<List<Document>> addCaptor = ArgumentCaptor.forClass(List.class);
		verify(vectorStore).add(addCaptor.capture());

		List<Document> chunks = addCaptor.getValue();
		String parentId = DocumentSeeder.seedId("long-doc.txt", null, null);
		assertThat(chunks.size()).isGreaterThan(1);
		assertThat(chunks).allSatisfy(document -> {
			assertThat(document.getMetadata()).containsEntry("source", "long-doc.txt")
				.containsEntry("kind", "seed")
				.containsEntry("type", "text")
				.containsEntry("parent_document_id", parentId)
				.containsEntry("total_chunks", chunks.size());
			assertThat(document.getId())
				.isEqualTo(DocumentSeeder.chunkSeedId(parentId, (Integer) document.getMetadata().get("chunk_index")));
		});
		assertThat(chunks).extracting(document -> document.getMetadata().get("chunk_index"))
			.containsExactlyElementsOf(java.util.stream.IntStream.range(0, chunks.size()).boxed().toList());
		assertThat(chunks.get(0).getText()).contains("Retrieval augmented generation");

		// Re-running should produce identical chunk IDs (idempotent upsert).
		new DocumentSeeder(vectorStore, properties).run(null);
		verify(vectorStore, org.mockito.Mockito.times(2)).add(addCaptor.capture());
		assertThat(addCaptor.getAllValues().get(0)).extracting(Document::getId)
			.containsExactlyElementsOf(addCaptor.getAllValues().get(1).stream().map(Document::getId).toList());
	}

}
