package com.example.rag.document;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.ai.document.Document;
import org.springframework.core.io.Resource;

import com.example.rag.api.DownloadLink;

class DocumentDownloadServiceTest {

	@TempDir
	Path uploadDir;

	@Test
	void findsSeededSpreadsheetAndReturnsDownloadLink() {
		DocumentDownloadService service = new DocumentDownloadService(this.uploadDir);

		List<DownloadLink> spreadsheets = service.spreadsheets();

		assertThat(spreadsheets).extracting(DownloadLink::source).contains("monthly-bills.xlsx");
		DownloadLink bills = spreadsheets.stream()
			.filter(link -> "monthly-bills.xlsx".equals(link.source()))
			.findFirst()
			.orElseThrow();
		assertThat(bills.type()).isEqualTo("spreadsheet");
		assertThat(bills.url()).isEqualTo("/api/rag/documents/monthly-bills.xlsx/download");
		assertThat(bills.size()).isPositive();
		assertThat(service.downloadUrl("monthly-bills.xlsx")).isEqualTo(bills.url());
	}

	@Test
	void detectsDownloadIntentForSpreadsheets() {
		DocumentDownloadService service = new DocumentDownloadService(this.uploadDir);

		List<DownloadLink> links = service.downloadsForQuestion("Please download the spreadsheet", List.of());

		assertThat(links).extracting(DownloadLink::source).contains("monthly-bills.xlsx");
		assertThat(service.downloadsForQuestion("What is in the spreadsheet?", List.of())).isEmpty();
		assertThat(service.downloadsForQuestion("Download the PDF", List.of())).isEmpty();
	}

	@Test
	void prefersExplicitFilenameAndRetrievedContext() throws Exception {
		DocumentDownloadService service = new DocumentDownloadService(this.uploadDir);
		service.saveUpload("bills-2026.xlsx", "b".getBytes(StandardCharsets.UTF_8));
		service.saveUpload("budget.csv", "c".getBytes(StandardCharsets.UTF_8));
		Document retrieved = Document.builder()
			.id("1")
			.text("content")
			.metadata("source", "budget.csv")
			.build();

		assertThat(service.downloadsForQuestion("Download budget.csv", List.of()))
			.extracting(DownloadLink::source)
			.containsExactly("budget.csv");
		assertThat(service.downloadsForQuestion("Download the spreadsheet", List.of(retrieved)))
			.extracting(DownloadLink::source)
			.containsExactly("budget.csv");
	}

	@Test
	void persistsUploadedBytesAndServesThemBack() throws Exception {
		DocumentDownloadService service = new DocumentDownloadService(this.uploadDir);
		byte[] bytes = "name,amount\nCoffee,4.50\n".getBytes(StandardCharsets.UTF_8);

		service.saveUpload("expenses.csv", bytes);

		assertThat(service.availableFiles()).extracting(DownloadLink::source).contains("expenses.csv");
		Resource resource = service.resolve("expenses.csv").orElseThrow();
		assertThat(resource.getInputStream().readAllBytes()).isEqualTo(bytes);
	}

	@Test
	void rejectsPathTraversalAndUnknownFiles() throws Exception {
		DocumentDownloadService service = new DocumentDownloadService(this.uploadDir);

		assertThat(service.resolve("../application.properties")).isEmpty();
		assertThat(service.resolve("secret.pdf")).isEmpty();
		assertThat(service.downloadUrl("../application.properties")).isNull();
		assertThatThrownBy(() -> service.saveUpload("../escape.xlsx", new byte[] { 1 }))
			.isInstanceOf(IllegalArgumentException.class);
		assertThat(Files.exists(this.uploadDir.getParent().resolve("escape.xlsx"))).isFalse();
	}

}
