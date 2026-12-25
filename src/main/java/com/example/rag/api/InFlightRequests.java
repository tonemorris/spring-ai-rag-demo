package com.example.rag.api;

import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/** Tracks the thread working on each question so another HTTP call can interrupt it. */
class InFlightRequests {

	private final Map<String, Thread> running = new ConcurrentHashMap<>();

	<T> T run(String requestId, Supplier<T> work) {
		if (requestId == null) {
			return work.get();
		}
		this.running.put(requestId, Thread.currentThread());
		try {
			return work.get();
		}
		catch (RuntimeException ex) {
			if (Thread.currentThread().isInterrupted()) {
				throw new CancellationException("Question cancelled");
			}
			throw ex;
		}
		finally {
			this.running.remove(requestId);
			// Request threads are pooled, so never leave the interrupt flag set.
			Thread.interrupted();
		}
	}

	boolean cancel(String requestId) {
		// computeIfPresent makes interrupt and removal mutually exclusive.
		return this.running.computeIfPresent(requestId, (id, thread) -> {
			thread.interrupt();
			return thread;
		}) != null;
	}

}
