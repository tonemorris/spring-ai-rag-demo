package com.example.rag.api;

public record AnswerRequest(String question, Boolean webAccess, String model, String requestId) {

	public boolean webAccessEnabled() {
		return webAccess == null || webAccess;
	}

}
