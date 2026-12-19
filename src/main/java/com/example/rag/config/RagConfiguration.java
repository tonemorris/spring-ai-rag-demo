package com.example.rag.config;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.vectorstore.QuestionAnswerAdvisor;
import org.springframework.ai.chat.prompt.PromptTemplate;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.SimpleVectorStore;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(RagProperties.class)
public class RagConfiguration {

	private static final String RAG_TEMPLATE = """
			Answer the user's question using only the information in the context below.
			If the context does not contain the answer, say "I don't know".

			Context:
			{question_answer_context}

			Question:
			{query}

			Answer:
			""";

	@Bean
	VectorStore vectorStore(EmbeddingModel embeddingModel) {
		return SimpleVectorStore.builder(embeddingModel).build();
	}

	@Bean
	ChatClient ragChatClient(ChatClient.Builder chatClientBuilder, VectorStore vectorStore, RagProperties properties) {
		SearchRequest searchRequest = SearchRequest.builder()
			.topK(properties.topK())
			.similarityThreshold(properties.similarityThreshold())
			.build();

		QuestionAnswerAdvisor advisor = QuestionAnswerAdvisor.builder(vectorStore)
			.searchRequest(searchRequest)
			.promptTemplate(new PromptTemplate(RAG_TEMPLATE))
			.build();

		return chatClientBuilder.defaultAdvisors(advisor).build();
	}

}
