package com.example.rag.api;

public record AnswerRequest(String question, Boolean webAccess, String model, String requestId,
		java.util.List<String> attachments, Boolean agent) {

	public boolean agentEnabled() {
		return agent != null && agent;
	}

	public boolean webAccessEnabled() {
		return webAccess == null || webAccess;
	}

}
