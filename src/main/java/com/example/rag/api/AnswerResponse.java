package com.example.rag.api;

import java.util.List;

public record AnswerResponse(String answer, List<Source> sources, List<DownloadLink> downloads) {

	public AnswerResponse(String answer, List<Source> sources) {
		this(answer, sources, List.of());
	}

}
