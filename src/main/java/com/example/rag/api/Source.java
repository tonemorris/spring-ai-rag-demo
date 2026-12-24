package com.example.rag.api;

public record Source(String source, String excerpt, Double score, String url, String type) {

	public Source(String source, String excerpt, Double score) {
		this(source, excerpt, score, null, "document");
	}

}
