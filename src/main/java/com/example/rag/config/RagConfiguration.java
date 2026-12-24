package com.example.rag.config;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.vectorstore.QuestionAnswerAdvisor;
import org.springframework.ai.chat.prompt.PromptTemplate;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.example.rag.web.WebSearchProperties;

@Configuration
@EnableConfigurationProperties({ RagProperties.class, WebSearchProperties.class })
public class RagConfiguration {

	private static final String RAG_TEMPLATE = """
			You are a hybrid assistant with two knowledge sources:
			1. The local document context below (from the vector database).
			2. Internet research results appended to the question below, gathered automatically
			   by a LangChain4j web pipeline when web access is enabled.

			Prefer the local document context for questions about the loaded documents.
			Use the internet research results when the local context does not contain the answer,
			or when the question asks for recent, current, or external information. Answer directly
			from the information you received; never tell the user where to look or suggest websites
			to visit. Cite the names of documents and/or the URLs of web pages you actually received.
			Never invent web sources or claim to have searched the web without research results. If
			neither source contains the answer, say "I don't know".

			Local document context:
			{question_answer_context}

			Question and internet research results:
			{query}

			Answer:
			""";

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
