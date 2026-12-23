package com.example.rag.config;

import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "rag")
public record RagProperties(int topK, double similarityThreshold, List<String> documents, List<String> pdfDocuments,
		List<String> excelDocuments, boolean seedDocuments) {

	public RagProperties {
		if (topK <= 0) {
			throw new IllegalArgumentException("rag.top-k must be greater than zero");
		}
		if (similarityThreshold < 0 || similarityThreshold > 1) {
			throw new IllegalArgumentException("rag.similarity-threshold must be between 0 and 1");
		}
		documents = documents == null ? List.of() : List.copyOf(documents);
		pdfDocuments = pdfDocuments == null ? List.of() : List.copyOf(pdfDocuments);
		excelDocuments = excelDocuments == null ? List.of() : List.copyOf(excelDocuments);
	}

}
