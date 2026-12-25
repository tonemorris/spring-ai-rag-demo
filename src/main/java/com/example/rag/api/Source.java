package com.example.rag.api;

public record Source(String source, String excerpt, Double score, String url, String type, String downloadUrl) {

	public Source(String source, String excerpt, Double score) {
		this(source, excerpt, score, null, "document", null);
	}

	public Source(String source, String excerpt, Double score, String url, String type) {
		this(source, excerpt, score, url, type, null);
	}

}
