package com.example.rag.config;

import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.ollama.OllamaEmbeddingModel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

/** Uses task prefixes only when the configured Ollama embedding model is a Nomic one. */
@Configuration
@ConditionalOnExpression("'${spring.ai.ollama.embedding.model:}'.startsWith('nomic-embed-text')")
public class EmbeddingConfiguration {

	@Bean
	@Primary
	EmbeddingModel prefixedEmbeddingModel(OllamaEmbeddingModel ollamaEmbeddingModel) {
		return new PrefixedEmbeddingModel(ollamaEmbeddingModel);
	}

}
