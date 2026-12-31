package com.example.rag;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.SimpleVectorStore;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
		"rag.seed-documents=false", "spring.datasource.url=jdbc:h2:mem:console-test" })
class RagDemoApplicationTests {

	@MockitoBean
	private EmbeddingModel embeddingModel;

	@Autowired
	private DataSource dataSource;

	@Autowired
	private VectorStore vectorStore;

	@LocalServerPort
	private int port;

	@Test
	void contextLoadsWithH2AndLocalVectorStore() throws Exception {
		try (var connection = this.dataSource.getConnection()) {
			assertThat(connection.getMetaData().getURL()).startsWith("jdbc:h2:");
			try (var statement = connection.createStatement();
				 var results = statement.executeQuery(
						 "SELECT COUNT(*) FROM ORDERS WHERE ORDER_ID LIKE 'ORD-100_'")) {
				assertThat(results.next()).isTrue();
				assertThat(results.getInt(1)).isEqualTo(5);
			}
		}
		assertThat(this.vectorStore).isInstanceOf(SimpleVectorStore.class);

		HttpRequest request = HttpRequest.newBuilder()
				.uri(URI.create("http://localhost:" + this.port + "/h2-console"))
				.GET()
				.build();
		HttpResponse<String> response = HttpClient.newBuilder()
				.followRedirects(HttpClient.Redirect.NORMAL)
				.build()
				.send(request, HttpResponse.BodyHandlers.ofString());
		assertThat(response.statusCode()).isEqualTo(200);
	}

	@TestConfiguration
	static class TestConfig {

		@Bean
		ChatClient.Builder chatClientBuilder() {
			ChatClient.Builder builder = mock(ChatClient.Builder.class);
			when(builder.build()).thenReturn(mock(ChatClient.class));
			return builder;
		}

	}

}
