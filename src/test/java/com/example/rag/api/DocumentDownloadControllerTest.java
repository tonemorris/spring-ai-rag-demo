package com.example.rag.api;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Path;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.example.rag.document.DocumentDownloadService;

class DocumentDownloadControllerTest {

	@TempDir
	Path uploadDir;

	private MockMvc mockMvc;

	@BeforeEach
	void setUp() {
		this.mockMvc = MockMvcBuilders
			.standaloneSetup(new DocumentDownloadController(new DocumentDownloadService(this.uploadDir)))
			.build();
	}

	@Test
	void listsAvailableFilesWithDownloadUrls() throws Exception {
		this.mockMvc.perform(get("/api/rag/documents"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$[?(@.source == 'monthly-bills.xlsx')].url")
				.value(org.hamcrest.Matchers.hasItem("/api/rag/documents/monthly-bills.xlsx/download")))
			.andExpect(jsonPath("$[?(@.source == 'monthly-bills.xlsx')].type")
				.value(org.hamcrest.Matchers.hasItem("spreadsheet")));
	}

	@Test
	void servesSpreadsheetAsAttachment() throws Exception {
		this.mockMvc.perform(get("/api/rag/documents/monthly-bills.xlsx/download"))
			.andExpect(status().isOk())
			.andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION,
					org.hamcrest.Matchers.containsString("attachment")))
			.andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION,
					org.hamcrest.Matchers.containsString("monthly-bills.xlsx")))
			.andExpect(content().contentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"));
	}

	@Test
	void unknownOrInvalidFileReturnsNotFound() throws Exception {
		this.mockMvc.perform(get("/api/rag/documents/does-not-exist.xlsx/download"))
			.andExpect(status().isNotFound());
		this.mockMvc.perform(get("/api/rag/documents/application.properties/download"))
			.andExpect(status().isNotFound());
	}

}
