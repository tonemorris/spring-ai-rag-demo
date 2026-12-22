package com.example.rag.document;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.core.io.support.ResourcePatternResolver;
import org.springframework.stereotype.Component;
import org.springframework.util.StreamUtils;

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
		List<Document> documents = new ArrayList<>();
		for (String location : this.properties.documents()) {
			for (Resource resource : this.resourcePatternResolver.getResources(location)) {
				documents.add(toDocument(resource));
			}
		}

		if (!documents.isEmpty()) {
			// Remove any previously seeded copies so restarts remain idempotent.
			this.vectorStore.delete(documents.stream().map(Document::getId).toList());
			this.vectorStore.add(documents);
		}
	}

	private Document toDocument(Resource resource) throws IOException {
		String filename = resource.getFilename();
		if (filename == null) {
			throw new IOException("Cannot seed document without a filename: " + resource);
		}

		try (InputStream inputStream = resource.getInputStream()) {
			String text = StreamUtils.copyToString(inputStream, StandardCharsets.UTF_8);
			return Document.builder()
				.id(UUID.nameUUIDFromBytes(("seed:" + filename).getBytes(StandardCharsets.UTF_8)).toString())
				.text(text)
				.metadata("source", filename)
				.metadata("kind", "seed")
				.build();
		}
	}

}
