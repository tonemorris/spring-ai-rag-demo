package com.example.rag.web;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.client.RestClient;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.rag.content.Content;
import dev.langchain4j.rag.content.retriever.ContentRetriever;
import dev.langchain4j.rag.query.Query;

/**
 * US weather forecasts from the National Weather Service. The question must name a ZIP code
 * or a "City ST" place; Zippopotam.us turns that into coordinates.
 */
public class WeatherContentRetriever implements ContentRetriever {

	private static final Logger logger = LoggerFactory.getLogger(WeatherContentRetriever.class);

	private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

	private static final Pattern WEATHER = Pattern.compile(
			"(?i)\\b(weather|fore?cast|temperature|rain(ing)?|snow(ing)?)\\b");

	private static final Pattern ZIP = Pattern.compile("\\b(\\d{5})\\b");

	/** The leading ".*" picks the last "in/for/at" before the state code. */
	private static final Pattern CITY_STATE = Pattern.compile(
			".*\\b(?i:in|for|at)\\s+([A-Za-z][A-Za-z .'-]*?),?\\s+([A-Z]{2})\\b", Pattern.DOTALL);

	private final RestClient restClient;

	public WeatherContentRetriever(RestClient restClient) {
		this.restClient = restClient;
	}

	/** True when this is a weather question with a place we can look up. */
	public boolean handles(String question) {
		return question != null && WEATHER.matcher(question).find() && location(question).isPresent();
	}

	/** Returns the Zippopotam path for the place in the question. */
	static Optional<String> location(String question) {
		Matcher zip = ZIP.matcher(question);
		if (zip.find()) {
			return Optional.of(zip.group(1));
		}
		Matcher city = CITY_STATE.matcher(question);
		if (city.find()) {
			return Optional.of(city.group(2).toLowerCase(Locale.ROOT) + "/"
					+ city.group(1).trim().toLowerCase(Locale.ROOT));
		}
		return Optional.empty();
	}

	@Override
	public List<Content> retrieve(Query query) {
		if (query == null || !handles(query.text())) {
			return List.of();
		}
		String place = location(query.text()).orElseThrow();
		try {
			JsonNode found = get(zippopotamUrl(place)).path("places").path(0);
			String latitude = String.format(Locale.ROOT, "%.4f", Double.parseDouble(found.path("latitude").asText()));
			String longitude = String.format(Locale.ROOT, "%.4f", Double.parseDouble(found.path("longitude").asText()));
			JsonNode point = get("https://api.weather.gov/points/" + latitude + "," + longitude).path("properties");
			JsonNode periods = get(point.path("forecast").asText()).path("properties").path("periods");
			if (periods.isEmpty()) {
				return List.of();
			}
			LocalDate today = LocalDate.now(ZoneId.of(point.path("timeZone").asText("America/New_York")));
			String url = "https://forecast.weather.gov/MapClick.php?lat=" + latitude + "&lon=" + longitude;
			String title = "National Weather Service forecast for " + found.path("place name").asText(place);
			Metadata metadata = new Metadata().put("url", url).put("title", title).put("source", title)
				.put("type", "web");
			return List.of(Content.from(TextSegment.from(format(title, today, periods), metadata)));
		}
		catch (RuntimeException | JsonProcessingException ex) {
			logger.warn("Weather lookup failed for {}: {}", place, ex.getMessage());
			return List.of();
		}
	}

	static String format(String title, LocalDate today, JsonNode periods) {
		DateTimeFormatter day = DateTimeFormatter.ofPattern("EEEE, MMMM d", Locale.ENGLISH);
		StringBuilder text = new StringBuilder(title).append("\nToday is ").append(today.format(day))
			.append(". Tomorrow is ").append(today.plusDays(1).format(day)).append(".\n");
		for (int i = 0; i < Math.min(periods.size(), 8); i++) {
			JsonNode period = periods.get(i);
			LocalDate date = OffsetDateTime.parse(period.path("startTime").asText()).toLocalDate();
			text.append(date.format(day)).append(" (").append(period.path("name").asText()).append("): ")
				.append(period.path("detailedForecast").asText()).append('\n');
		}
		return text.toString();
	}

	private static String zippopotamUrl(String place) {
		return "https://api.zippopotam.us/us/" + place;
	}

	private JsonNode get(String url) throws JsonProcessingException {
		String json = this.restClient.get().uri(url).retrieve().body(String.class);
		return OBJECT_MAPPER.readTree(json == null ? "{}" : json);
	}

}
