package com.example.rag.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class WeatherContentRetrieverTest {

	@Test
	void findsThePlaceInAWeatherQuestion() {
		assertThat(WeatherContentRetriever.location("weather forcast for tomorrow in Coatesville PA 19320?"))
			.contains("19320");
		assertThat(WeatherContentRetriever.location("weather forecast for tomorrow in West Chester, PA?"))
			.contains("pa/west chester");
		assertThat(WeatherContentRetriever.location("what is the weather like?")).isEmpty();
	}

}
