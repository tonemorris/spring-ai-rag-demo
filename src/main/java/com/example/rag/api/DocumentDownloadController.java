package com.example.rag.api;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.example.rag.document.DocumentDownloadService;

/** Lists local documents and serves them as file downloads. */
@RestController
public class DocumentDownloadController {

	private final DocumentDownloadService downloadService;

	public DocumentDownloadController(DocumentDownloadService downloadService) {
		this.downloadService = downloadService;
	}

	@GetMapping("/api/rag/documents")
	public List<DownloadLink> available() {
		return this.downloadService.availableFiles();
	}

	@GetMapping("/api/rag/documents/{name}/download")
	public ResponseEntity<Resource> download(@PathVariable String name) throws IOException {
		Resource resource = this.downloadService.resolve(name)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Document not found"));
		MediaType contentType = MediaTypeFactory.getMediaType(name).orElse(MediaType.APPLICATION_OCTET_STREAM);
		return ResponseEntity.ok()
			.contentType(contentType)
			.header(HttpHeaders.CONTENT_DISPOSITION,
					ContentDisposition.attachment().filename(name, StandardCharsets.UTF_8).build().toString())
			.body(resource);
	}

}
