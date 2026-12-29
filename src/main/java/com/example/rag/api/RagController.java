package com.example.rag.api;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.util.Map;
import java.util.concurrent.CancellationException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import com.example.rag.rag.RagService;

import tools.jackson.databind.json.JsonMapper;

@RestController
@RequestMapping("/api/rag")
public class RagController {

	private static final Logger logger = LoggerFactory.getLogger(RagController.class);

	private final RagService ragService;

	private final InFlightRequests inFlight = new InFlightRequests();

	private final JsonMapper json = JsonMapper.builder().build();

	public RagController(RagService ragService) {
		this.ragService = ragService;
	}

	@PostMapping("/ask")
	public AnswerResponse answer(@RequestBody AnswerRequest request) {
		try {
			AnswerResponse response = this.inFlight.run(request.requestId(),
					() -> this.ragService.answer(request.question(), request.webAccessEnabled(), request.model(),
							request.attachments()));
			logger.info("Generated RAG answer: {}", response.answer());
			return response;
		}
		catch (CancellationException ex) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, ex.getMessage());
		}
		catch (IllegalArgumentException ex) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, ex.getMessage());
		}
	}

	/**
	 * Like /ask, but writes one JSON object per line while the model is generating:
	 * {"type":"token","text":...} repeatedly, then {"type":"done","response":...} or
	 * {"type":"error","message":...}.
	 */
	@PostMapping(path = "/ask/stream", produces = MediaType.APPLICATION_NDJSON_VALUE)
	public ResponseEntity<StreamingResponseBody> stream(@RequestBody AnswerRequest request) {
		if (!StringUtils.hasText(request.question())) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "question must not be blank");
		}
		StreamingResponseBody body = output -> {
			try {
				AnswerResponse response = this.inFlight.run(request.requestId(),
						() -> this.ragService.answer(request.question(), request.webAccessEnabled(), request.model(),
								request.attachments(),
								token -> writeLine(output, Map.of("type", "token", "text", token))));
				logger.info("Generated RAG answer: {}", response.answer());
				writeLine(output, Map.of("type", "done", "response", response));
			}
			catch (CancellationException ex) {
				writeLine(output, Map.of("type", "error", "message", "Question cancelled"));
			}
			catch (UncheckedIOException ex) {
				logger.info("Client disconnected while streaming");
			}
			catch (RuntimeException ex) {
				logger.error("Streaming answer failed", ex);
				writeLine(output, Map.of("type", "error", "message", "Could not generate an answer"));
			}
		};
		return ResponseEntity.ok()
				.contentType(MediaType.APPLICATION_NDJSON)
				.header("Cache-Control", "no-cache")
				.header("X-Accel-Buffering", "no")
				.body(body);
	}

	private void writeLine(OutputStream output, Object event) {
		try {
			output.write(this.json.writeValueAsBytes(event));
			output.write('\n');
			output.flush();
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

	@DeleteMapping("/ask/{requestId}")
	public void cancel(@PathVariable String requestId) {
		if (this.inFlight.cancel(requestId)) {
			logger.info("Cancelled question {}", requestId);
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
