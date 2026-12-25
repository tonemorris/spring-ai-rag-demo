package com.example.rag.api;

import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;

/** Lists the chat models installed in Ollama so the UI can offer them. */
@RestController
public class ModelController {

	private final RestClient ollama;

	private final String defaultModel;

	public ModelController(@Value("${spring.ai.ollama.base-url}") String baseUrl,
			@Value("${spring.ai.ollama.chat.model}") String defaultModel) {
		this.ollama = RestClient.create(baseUrl);
		this.defaultModel = defaultModel;
	}

	@GetMapping("/api/rag/models")
	public Models models() {
		Tags tags = this.ollama.get().uri("/api/tags").retrieve().body(Tags.class);
		List<String> names = tags == null || tags.models() == null ? List.of()
				: tags.models().stream().map(Tag::name).filter(name -> !name.contains("embed")).sorted().toList();
		return new Models(this.defaultModel, names);
	}

	public record Models(String defaultModel, List<String> models) {
	}

	record Tags(List<Tag> models) {
	}

	record Tag(String name) {
	}

}
