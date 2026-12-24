package com.example.rag.web;

import java.util.List;

/**
 * Performs an outbound HTTP REST call to a web search provider and returns normalized results.
 */
public interface WebSearchClient {

	String providerName();

	List<WebResult> search(String query, int maxResults);

}
