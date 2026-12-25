package com.example.rag.web;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.rag.content.Content;
import dev.langchain4j.rag.content.retriever.ContentRetriever;
import dev.langchain4j.rag.query.Query;

/**
 * LangChain4j {@link ContentRetriever} for live sports schedules and scores using
 * ESPN's public scoreboard REST API. Wikipedia and news search rarely carry the
 * current day's schedule; this retriever resolves the league and date from the
 * question alone (no URL supplied) and injects the games into the web pipeline.
 */
public class EspnScoreboardContentRetriever implements ContentRetriever {

	private static final Logger logger = LoggerFactory.getLogger(EspnScoreboardContentRetriever.class);

	private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

	private static final String BASE_URL = "https://site.api.espn.com/apis/site/v2/sports";

	private static final Pattern SCHEDULE_INTENT = Pattern.compile(
			"(?i)\\b(schedule|games?|matchups?|scores?|results?|tipoff|tip-off|played|playing|match)\\b");

	private static final Pattern CHRISTMAS = Pattern.compile("(?i)(christ?mas|xmas|dec(?:ember)?\\s+25(?:st)?|12/25)");

	private static final Pattern EXPLICIT_DATE = Pattern.compile(
			"(?i)\\b(january|february|march|april|may|june|july|august|september|october|november|december)"
					+ "\\s+(\\d{1,2})(?:st|nd|rd|th)?(?:,?\\s*(20\\d{2}))?");

	private static final Pattern LEAGUE_DATE = Pattern.compile("(20\\d{2})-(\\d{2})-(\\d{2})");

	private final RestClient restClient;

	public EspnScoreboardContentRetriever(RestClient restClient) {
		this.restClient = restClient;
	}

	@Override
	public List<Content> retrieve(Query query) {
		if (query == null || query.text() == null) {
			return List.of();
		}
		String text = query.text().trim();
		if (!SCHEDULE_INTENT.matcher(text).find()) {
			return List.of();
		}
		String leaguePath = detectLeague(text);
		if (leaguePath == null) {
			return List.of();
		}
		LocalDate date = detectDate(text);
		String dateParam = date.format(DateTimeFormatter.BASIC_ISO_DATE);
		String apiUrl = BASE_URL + "/" + leaguePath + "/scoreboard?dates=" + dateParam;

		try {
			String json = this.restClient.get()
				.uri(apiUrl)
				.header(HttpHeaders.USER_AGENT, "SpringAiRagDemo/1.0 (+https://github.com/tonemorris/spring-ai-rag-demo)")
				.retrieve()
				.body(String.class);
			if (json == null) {
				return List.of();
			}
			String summary = formatSchedule(OBJECT_MAPPER.readTree(json), leaguePath, date);
			if (summary == null) {
				return List.of();
			}
			String sport = leaguePath.substring(0, leaguePath.indexOf('/'));
			String league = leaguePath.substring(leaguePath.indexOf('/') + 1).toUpperCase(Locale.ROOT);
			String pageUrl = "https://www.espn.com/" + sport + "/scoreboard/_/date/" + dateParam;
			String title = league + " Games on " + date.format(DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.ENGLISH))
					+ " (ESPN)";
			Metadata metadata = new Metadata()
				.put("url", pageUrl)
				.put("title", title)
				.put("source", title)
				.put("type", "web");
			return List.of(Content.from(TextSegment.from(summary, metadata)));
		}
		catch (RuntimeException | JsonProcessingException ex) {
			logger.debug("ESPN scoreboard lookup failed for {} on {}: {}", leaguePath, dateParam, ex.getMessage());
			return List.of();
		}
	}

	static String detectLeague(String text) {
		String lower = text.toLowerCase(Locale.ROOT);
		if (lower.matches(".*\\b(nba|basketball|lakers|celtics|knicks|warriors)\\b.*")) {
			return "basketball/nba";
		}
		if (lower.matches(".*\\b(nfl|super bowl|football|chiefs|eagles|cowboys)\\b.*")) {
			return "football/nfl";
		}
		if (lower.matches(".*\\b(mlb|baseball|yankees|dodgers|world series)\\b.*")) {
			return "baseball/mlb";
		}
		if (lower.matches(".*\\b(nhl|hockey|rangers|bruins|stanley cup)\\b.*")) {
			return "hockey/nhl";
		}
		return null;
	}

	static LocalDate detectDate(String text) {
		LocalDate today = LocalDate.now(ZoneId.of("America/New_York"));
		Matcher explicit = EXPLICIT_DATE.matcher(text);
		if (explicit.find()) {
			int month = java.time.Month.valueOf(explicit.group(1).toUpperCase(Locale.ROOT)).getValue();
			int day = Integer.parseInt(explicit.group(2));
			int year = explicit.group(3) == null ? today.getYear() : Integer.parseInt(explicit.group(3));
			try {
				return LocalDate.of(year, month, day);
			}
			catch (java.time.DateTimeException ex) {
				return today;
			}
		}
		Matcher iso = LEAGUE_DATE.matcher(text);
		if (iso.find()) {
			return LocalDate.of(Integer.parseInt(iso.group(1)), Integer.parseInt(iso.group(2)),
					Integer.parseInt(iso.group(3)));
		}
		if (CHRISTMAS.matcher(text).find()) {
			LocalDate christmas = LocalDate.of(today.getYear(), 12, 25);
			return christmas.isBefore(today.minusDays(1)) ? christmas.plusYears(1) : christmas;
		}
		if (text.toLowerCase(Locale.ROOT).contains("tomorrow")) {
			return today.plusDays(1);
		}
		if (text.toLowerCase(Locale.ROOT).contains("yesterday")) {
			return today.minusDays(1);
		}
		return today;
	}

	static String formatSchedule(JsonNode body, String leaguePath, LocalDate date) {
		JsonNode events = body.path("events");
		if (!events.isArray() || events.isEmpty()) {
			return null;
		}
		String league = leaguePath.substring(leaguePath.indexOf('/') + 1).toUpperCase(Locale.ROOT);
		StringBuilder summary = new StringBuilder(league).append(" schedule for ")
			.append(date.format(DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.ENGLISH)))
			.append(" (source: ESPN):\n");
		for (JsonNode event : events) {
			String name = event.path("name").asText("");
			String status = event.path("status").path("type").path("shortDetail").asText("");
			summary.append("- ").append(name);
			if (!status.isBlank()) {
				summary.append(" [").append(status).append("]");
			}
			JsonNode competitions = event.path("competitions");
			if (competitions.isArray() && !competitions.isEmpty()) {
				List<String> scores = new ArrayList<>();
				for (JsonNode competitor : competitions.get(0).path("competitors")) {
					String team = competitor.path("team").path("displayName").asText("");
					String score = competitor.path("score").asText("");
					if (!team.isBlank() && !score.isBlank()) {
						scores.add(team + " " + score);
					}
				}
				if (!scores.isEmpty()) {
					summary.append(" (").append(String.join(", ", scores)).append(")");
				}
			}
			summary.append("\n");
		}
		return summary.toString().trim();
	}

}
