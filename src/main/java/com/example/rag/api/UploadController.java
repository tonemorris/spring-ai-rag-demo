package com.example.rag.api;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.springframework.ai.document.Document;
import org.springframework.ai.reader.tika.TikaDocumentReader;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpStatus;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import com.example.rag.config.RagProperties;
import com.example.rag.document.DocumentDownloadService;

/** Adds an uploaded file to the vector store so later questions can use it. */
@RestController
public class UploadController {

	private static final Set<String> ALLOWED = Set.of("txt", "md", "csv", "pdf", "docx", "xlsx", "xls");

	private final VectorStore vectorStore;

	private final RagProperties properties;

	private final DocumentDownloadService downloadService;

	public UploadController(VectorStore vectorStore, RagProperties properties,
			DocumentDownloadService downloadService) {
		this.vectorStore = vectorStore;
		this.properties = properties;
		this.downloadService = downloadService;
	}

	@PostMapping("/api/rag/documents/upload")
	public Uploaded upload(@RequestParam("file") MultipartFile file) throws IOException {
		String name = StringUtils.getFilename(StringUtils.cleanPath(String.valueOf(file.getOriginalFilename())));
		String extension = String.valueOf(StringUtils.getFilenameExtension(name)).toLowerCase(Locale.ROOT);
		if (!ALLOWED.contains(extension)) {
			throw new ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Unsupported file type");
		}
		byte[] bytes = file.getBytes();

		List<Document> documents = new ArrayList<>();
		for (Document parsed : new TikaDocumentReader(new ByteArrayResource(bytes)).get()) {
			if (StringUtils.hasText(parsed.getText())) {
				documents.add(Document.builder()
					.text(parsed.getText().replaceAll("[ \\t\\u00A0]+", " "))
					.metadata("source", name)
					.metadata("kind", "upload")
					.build());
			}
		}
		if (documents.isEmpty()) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "No text found in the file");
		}

		List<Document> chunks = TokenTextSplitter.builder()
			.withChunkSize(this.properties.chunkSize())
			.withChunkOverlap(this.properties.chunkOverlap())
			.build()
			.split(documents);

		// Uploading the same file name again replaces the earlier upload.
		FilterExpressionBuilder filter = new FilterExpressionBuilder();
		this.vectorStore.delete(filter.and(filter.eq("source", name), filter.eq("kind", "upload")).build());
		this.vectorStore.add(chunks);
		this.downloadService.saveUpload(name, bytes);

		return new Uploaded(name, chunks.size());
	}

	public record Uploaded(String source, int chunks) {
	}

}
