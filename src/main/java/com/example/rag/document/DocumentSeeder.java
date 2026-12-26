package com.example.rag.document;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.springframework.ai.document.Document;
import org.springframework.ai.reader.ExtractedTextFormatter;
import org.springframework.ai.reader.pdf.PagePdfDocumentReader;
import org.springframework.ai.reader.pdf.config.PdfDocumentReaderConfig;
import org.springframework.ai.reader.tika.TikaDocumentReader;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.core.io.support.ResourcePatternResolver;
import org.springframework.stereotype.Component;
import org.springframework.util.StreamUtils;
import org.springframework.util.StringUtils;

import com.example.rag.config.RagProperties;

@Component
@ConditionalOnProperty(prefix = "rag", name = "seed-documents", havingValue = "true", matchIfMissing = true)
public class DocumentSeeder implements ApplicationRunner {

	private final VectorStore vectorStore;

	private final RagProperties properties;

	private final ResourcePatternResolver resourcePatternResolver = new PathMatchingResourcePatternResolver();

	public DocumentSeeder(VectorStore vectorStore, RagProperties properties) {
		this.vectorStore = vectorStore;
		this.properties = properties;
	}

	@Override
	public void run(ApplicationArguments args) throws IOException {
		List<Document> sourceDocuments = new ArrayList<>();
		sourceDocuments.addAll(loadTextDocuments());
		sourceDocuments.addAll(loadPdfDocuments());
		sourceDocuments.addAll(loadExcelDocuments());

		if (sourceDocuments.isEmpty()) {
			return;
		}

		TokenTextSplitter splitter = TokenTextSplitter.builder()
			.withChunkSize(this.properties.chunkSize())
			.withChunkOverlap(this.properties.chunkOverlap())
			.build();

		List<Document> chunks = new ArrayList<>();
		for (Document chunk : splitter.split(sourceDocuments)) {
			int chunkIndex = ((Number) chunk.getMetadata().get("chunk_index")).intValue();
			String parentId = String.valueOf(chunk.getMetadata().get("parent_document_id"));
			chunks.add(Document.builder()
				.id(chunkSeedId(parentId, chunkIndex))
				.text(chunk.getText())
				.metadata(chunk.getMetadata())
				.build());
		}

		if (chunks.isEmpty()) {
			return;
		}

		// Remove previously seeded parent documents and chunks so restarts remain idempotent.
		List<String> idsToDelete = new ArrayList<>();
		sourceDocuments.stream().map(Document::getId).forEach(idsToDelete::add);
		chunks.stream().map(Document::getId).forEach(idsToDelete::add);
		this.vectorStore.delete(idsToDelete);
		this.vectorStore.add(chunks);
	}

	private List<Document> loadTextDocuments() throws IOException {
		List<Document> documents = new ArrayList<>();
		for (String location : this.properties.documents()) {
			for (Resource resource : this.resourcePatternResolver.getResources(location)) {
				if (isPdf(resource) || isExcel(resource)) {
					continue;
				}
				documents.add(toTextDocument(resource));
			}
		}
		return documents;
	}

	private List<Document> loadPdfDocuments() throws IOException {
		List<Document> documents = new ArrayList<>();
		for (String location : this.properties.pdfDocuments()) {
			for (Resource resource : this.resourcePatternResolver.getResources(location)) {
				documents.addAll(toPdfDocuments(resource));
			}
		}
		return documents;
	}

	private List<Document> loadExcelDocuments() throws IOException {
		List<Document> documents = new ArrayList<>();
		for (String location : this.properties.excelDocuments()) {
			for (Resource resource : this.resourcePatternResolver.getResources(location)) {
				documents.addAll(toExcelDocuments(resource));
			}
		}
		return documents;
	}

	private List<Document> toPdfDocuments(Resource resource) {
		String filename = requireFilename(resource);
		PdfDocumentReaderConfig config = PdfDocumentReaderConfig.builder()
			.withPageExtractedTextFormatter(ExtractedTextFormatter.builder()
				.withNumberOfBottomTextLinesToDelete(0)
				.withNumberOfTopPagesToSkipBeforeDelete(0)
				.build())
			.withPagesPerDocument(1)
			.build();

		List<Document> pages = new PagePdfDocumentReader(resource, config).get();
		List<Document> documents = new ArrayList<>();
		for (int i = 0; i < pages.size(); i++) {
			Document page = pages.get(i);
			if (!StringUtils.hasText(page.getText())) {
				continue;
			}
			int pageNumber = i + 1;
			documents.add(Document.builder()
				.id(seedId(filename, "page", pageNumber))
				.text(page.getText().replaceAll("[ \\t\\u00A0]+", " "))
				.metadata("source", filename)
				.metadata("kind", "seed")
				.metadata("type", "pdf")
				.metadata("page_number", pageNumber)
				.build());
		}
		return documents;
	}

	private List<Document> toExcelDocuments(Resource resource) {
		String filename = requireFilename(resource);
		List<Document> parsed = new TikaDocumentReader(resource).get();
		List<Document> documents = new ArrayList<>();
		for (int i = 0; i < parsed.size(); i++) {
			Document document = parsed.get(i);
			if (!StringUtils.hasText(document.getText())) {
				continue;
			}
			int part = i + 1;
			documents.add(Document.builder()
				.id(seedId(filename, "part", part))
				.text(document.getText())
				.metadata("source", filename)
				.metadata("kind", "seed")
				.metadata("type", "excel")
				.metadata("part_number", part)
				.build());
		}
		return documents;
	}

	private Document toTextDocument(Resource resource) throws IOException {
		String filename = requireFilename(resource);
		try (InputStream inputStream = resource.getInputStream()) {
			String text = StreamUtils.copyToString(inputStream, StandardCharsets.UTF_8);
			return Document.builder()
				.id(seedId(filename, null, null))
				.text(text)
				.metadata("source", filename)
				.metadata("kind", "seed")
				.metadata("type", "text")
				.build();
		}
	}

	private String requireFilename(Resource resource) {
		String filename = resource.getFilename();
		if (filename == null) {
			throw new IllegalArgumentException("Cannot seed document without a filename: " + resource);
		}
		return filename;
	}

	private boolean isPdf(Resource resource) {
		String filename = resource.getFilename();
		return filename != null && filename.toLowerCase(Locale.ROOT).endsWith(".pdf");
	}

	private boolean isExcel(Resource resource) {
		String filename = resource.getFilename();
		if (filename == null) {
			return false;
		}
		String lower = filename.toLowerCase(Locale.ROOT);
		return lower.endsWith(".xlsx") || lower.endsWith(".xls");
	}

	static String seedId(String filename, String partType, Integer partNumber) {
		String seed = partType == null ? "seed:" + filename : "seed:" + filename + ":" + partType + ":" + partNumber;
		return UUID.nameUUIDFromBytes(seed.getBytes(StandardCharsets.UTF_8)).toString();
	}

	static String chunkSeedId(String parentId, int chunkIndex) {
		return UUID.nameUUIDFromBytes((parentId + ":chunk:" + chunkIndex).getBytes(StandardCharsets.UTF_8)).toString();
	}

}
