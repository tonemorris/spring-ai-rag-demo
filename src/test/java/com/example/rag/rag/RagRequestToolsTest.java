package com.example.rag.rag;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import com.example.rag.service.OrderService;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

class RagRequestToolsTest {

	@Test
	void stopsRunningToolsAfterTheLimit() {
		AtomicInteger searches = new AtomicInteger();
		RagRequestTools tools = new RagRequestTools(query -> {
			searches.incrementAndGet();
			return List.of();
		}, null, false, List.of(), names -> List.of(), words -> List.of(), documents -> "",
				Mockito.mock(OrderService.class));

		for (int i = 0; i < RagRequestTools.MAX_TOOL_CALLS; i++) {
			tools.searchDocuments("query " + i);
		}

		assertThat(tools.searchDocuments("one more")).startsWith("Tool limit reached");
		assertThat(searches).hasValue(RagRequestTools.MAX_TOOL_CALLS);
	}

}
