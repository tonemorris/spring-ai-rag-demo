package com.example.rag.rag;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import com.example.rag.model.OrderEntity;
import com.example.rag.service.OrderService;
import org.junit.jupiter.api.Test;
import org.springframework.ai.tool.annotation.Tool;

class RagRequestToolsTest {

	@Test
	void stopsRunningToolsAfterTheLimit() {
		AtomicInteger searches = new AtomicInteger();
		RagRequestTools tools = new RagRequestTools(query -> {
			searches.incrementAndGet();
			return List.of();
		}, null, false, List.of(), names -> List.of(), words -> List.of(), documents -> "",
				mock(OrderService.class));

		for (int i = 0; i < RagRequestTools.MAX_TOOL_CALLS; i++) {
			tools.searchDocuments("query " + i);
		}

		assertThat(tools.searchDocuments("one more")).startsWith("Tool limit reached");
		assertThat(searches).hasValue(RagRequestTools.MAX_TOOL_CALLS);
	}

	@Test
	void orderToolsReturnReadableTextInsteadOfJson() throws Exception {
		OrderService orderService = mock(OrderService.class);
		OrderEntity order = new OrderEntity();
		order.setOrderId("ORD-123");
		order.setCustomerName("Alex");
		order.setProductName("Desk");
		order.setStatus("Processing");
		order.setCurrentLocation("Warehouse");
		order.setExpectedDelivery(LocalDate.of(2026, 12, 31));
		order.setTotalAmount(new BigDecimal("129.99"));
		order.setPaymentStatus("Paid");
		when(orderService.getOrderStatus("ORD-123")).thenReturn(order);
		when(orderService.cancelOrder("ORD-123")).thenReturn(order);
		RagRequestTools tools = tools(orderService);

		String status = tools.getOrderStatus("ORD-123");
		String cancelled = tools.cancelOrder("ORD-123");

		assertThat(status).startsWith("Order status").contains("Order ID: ORD-123", "Status: Processing",
				"Expected delivery: 2026-12-31", "Total amount: 129.99").doesNotContain("{", "}");
		assertThat(cancelled).startsWith("Order cancelled").contains("Order ID: ORD-123", "Status: Processing")
				.doesNotContain("{", "}");
		assertThat(RagRequestTools.class.getMethod("getOrderStatus", String.class)
				.getAnnotation(Tool.class).returnDirect()).isFalse();
		assertThat(RagRequestTools.class.getMethod("cancelOrder", String.class)
				.getAnnotation(Tool.class).returnDirect()).isFalse();
		assertThat(tools.orderToolUsed()).isTrue();
	}

	private static RagRequestTools tools(OrderService orderService) {
		return new RagRequestTools(query -> List.of(), null, false, List.of(), names -> List.of(),
				words -> List.of(), documents -> "", orderService);
	}

}
