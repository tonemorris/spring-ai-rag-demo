package com.example.rag.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import dev.langchain4j.rag.content.Content;
import dev.langchain4j.rag.query.Query;

class EspnScoreboardContentRetrieverTest {

	private final RestClient.Builder builder = RestClient.builder();

	private final MockRestServiceServer server = MockRestServiceServer.bindTo(this.builder).build();

	private final EspnScoreboardContentRetriever retriever = new EspnScoreboardContentRetriever(this.builder.build());

	@Test
	void detectsLeagueAndChristmasDate() {
		assertThat(EspnScoreboardContentRetriever.detectLeague("What is the NBA schedule for Christmas Day?"))
				.isEqualTo("basketball/nba");
		assertThat(EspnScoreboardContentRetriever.detectLeague("NFL scores yesterday"))
				.isEqualTo("football/nfl");
		assertThat(EspnScoreboardContentRetriever.detectLeague("What is RAG?")).isNull();
		assertThat(EspnScoreboardContentRetriever.detectDate("NBA schedule for December 25, 2025"))
				.isEqualTo(LocalDate.of(2025, 12, 25));
		LocalDate today = LocalDate.now(ZoneId.of("America/New_York"));
		LocalDate christmas = LocalDate.of(today.getYear(), 12, 25);
		if (christmas.isBefore(today.minusDays(1))) {
			christmas = christmas.plusYears(1);
		}
		assertThat(EspnScoreboardContentRetriever.detectDate("NBA schedule for Christmas Day"))
				.isEqualTo(christmas);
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
		this.server.expect(requestTo(containsString("/basketball/nba/scoreboard?dates=")))
				.andRespond(withSuccess(json, MediaType.APPLICATION_JSON));

		List<Content> contents = this.retriever.retrieve(
				Query.from("What is the NBA schedule for Christmas Day?"));

		this.server.verify();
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