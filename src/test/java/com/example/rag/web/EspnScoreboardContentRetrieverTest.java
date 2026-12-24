package com.example.rag.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.web.client.RestClient;

import dev.langchain4j.rag.content.Content;
import dev.langchain4j.rag.query.Query;

class EspnScoreboardContentRetrieverTest {

	private final RestClient restClient = mock(RestClient.class, org.mockito.Answers.RETURNS_DEEP_STUBS);

	private final EspnScoreboardContentRetriever retriever = new EspnScoreboardContentRetriever(this.restClient);

	@Test
	void detectsLeagueAndChristmasDate() {
		assertThat(EspnScoreboardContentRetriever.detectLeague("What is the NBA schedule for Christmas Day?"))
			.isEqualTo("basketball/nba");
		assertThat(EspnScoreboardContentRetriever.detectLeague("NFL scores yesterday"))
			.isEqualTo("football/nfl");
		assertThat(EspnScoreboardContentRetriever.detectLeague("What is RAG?")).isNull();
		assertThat(EspnScoreboardContentRetriever.detectDate("NBA schedule for December 25, 2025"))
			.isEqualTo(LocalDate.of(2025, 12, 25));
		assertThat(EspnScoreboardContentRetriever.detectDate("NBA schedule for Christmas Day"))
			.isEqualTo(LocalDate.of(LocalDate.now(java.time.ZoneId.of("America/New_York")).getYear(), 12, 25));
	}

	@Test
	void retrievesScheduleFromEspnScoreboardApi() {
		String json = """
				{"events":[
				  {"id":"401","name":"San Antonio Spurs at New York Knicks",
				   "status":{"type":{"shortDetail":"12/25 - 12:00 PM EST"}},
				   "competitions":[{"competitors":[
				     {"team":{"displayName":"San Antonio Spurs"},"score":"0"},
				     {"team":{"displayName":"New York Knicks"},"score":"0"}]}]},
				  {"id":"402","name":"Miami Heat at Boston Celtics",
				   "status":{"type":{"shortDetail":"12/25 - 2:30 PM EST"}}}
				]}
				""";
		when(this.restClient.get()
			.uri(anyString())
			.header(HttpHeaders.USER_AGENT, anyString())
			.retrieve()
			.body(String.class)).thenReturn(json);

		List<Content> contents = this.retriever.retrieve(
				Query.from("What is the NBA schedule for Christmas Day?"));

		assertThat(contents).hasSize(1);
		Content content = contents.get(0);
		assertThat(content.textSegment().text()).contains("NBA schedule for", "San Antonio Spurs at New York Knicks",
				"12:00 PM EST", "Miami Heat at Boston Celtics", "2:30 PM EST");
		assertThat(content.textSegment().metadata().getString("url"))
			.matches("https://www\\.espn\\.com/basketball/scoreboard/_/date/\\d{8}");
		assertThat(content.textSegment().metadata().getString("type")).isEqualTo("web");
	}

	@Test
	void returnsEmptyForNonScheduleQuestions() {
		assertThat(this.retriever.retrieve(Query.from("What is the capital of France?"))).isEmpty();
	}

}
