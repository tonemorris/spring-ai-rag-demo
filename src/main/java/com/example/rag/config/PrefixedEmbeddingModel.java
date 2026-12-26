package com.example.rag.config;

import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;

/**
 * Adds the task prefixes that nomic-embed-text expects. Only the text sent to the model
 * changes; stored chunks, source excerpts and prompts stay as they were.
 */
class PrefixedEmbeddingModel implements EmbeddingModel {

	static final String QUERY_PREFIX = "search_query: ";

	static final String DOCUMENT_PREFIX = "search_document: ";

	private final EmbeddingModel delegate;

	PrefixedEmbeddingModel(EmbeddingModel delegate) {
		this.delegate = delegate;
	}

	/** The vector store embeds questions through this method. */
	@Override
	public float[] embed(String text) {
		return this.delegate.embed(QUERY_PREFIX + text);
	}

	/** The vector store's batch embedding of documents reads each text through this method. */
	@Override
	public String getEmbeddingContent(Document document) {
		return DOCUMENT_PREFIX + this.delegate.getEmbeddingContent(document);
	}

	@Override
	public float[] embed(Document document) {
		return this.delegate.embed(getEmbeddingContent(document));
	}

	@Override
	public EmbeddingResponse call(EmbeddingRequest request) {
		return this.delegate.call(request);
	}

	@Override
	public int dimensions() {
		return this.delegate.dimensions();
	}

}
