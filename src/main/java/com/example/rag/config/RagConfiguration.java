package com.example.rag.config;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.example.rag.web.WebSearchProperties;

@Configuration
@EnableConfigurationProperties({ RagProperties.class, WebSearchProperties.class })
public class RagConfiguration {

	@Bean
	ChatClient ragChatClient(ChatClient.Builder chatClientBuilder) {
		return chatClientBuilder.build();
	}

}
