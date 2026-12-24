package com.example.rag.api;

public record AnswerRequest(String question, Boolean webAccess) {

	public boolean webAccessEnabled() {
		return webAccess == null || webAccess;
	}

}
