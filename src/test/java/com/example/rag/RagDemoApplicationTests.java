package com.example.rag;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = { "spring.ai.openai.api-key=test-key", "rag.seed-documents=false" })
class RagDemoApplicationTests {

	@Test
	void contextLoads() {
	}

}
