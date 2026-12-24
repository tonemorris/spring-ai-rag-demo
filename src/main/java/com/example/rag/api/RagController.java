package com.example.rag.api;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.example.rag.rag.RagService;

@RestController
@RequestMapping("/api/rag")
public class RagController {

	private static final Logger logger = LoggerFactory.getLogger(RagController.class);

	private final RagService ragService;

	public RagController(RagService ragService) {
		this.ragService = ragService;
	}

	@PostMapping("/ask")
	public AnswerResponse answer(@RequestBody AnswerRequest request) {
		try {
			AnswerResponse response = this.ragService.answer(request.question(), request.webAccessEnabled());
			logger.info("Generated RAG answer: {}", response.answer());
			return response;
		}
		catch (IllegalArgumentException ex) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, ex.getMessage());
		}
	}

	@PostMapping("/documents")
	public AddDocumentResponse addDocument(@RequestBody AddDocumentRequest request) {
		try {
			return this.ragService.addDocument(request.source(), request.text());
		}
		catch (IllegalArgumentException ex) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, ex.getMessage());
		}
	}

}
