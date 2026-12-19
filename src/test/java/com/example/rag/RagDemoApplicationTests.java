package com.example.rag;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = { "rag.seed-documents=false" })
class RagDemoApplicationTests {

	@Test
	void contextLoads() {
	}

}
