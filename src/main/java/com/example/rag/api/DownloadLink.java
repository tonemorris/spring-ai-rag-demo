package com.example.rag.api;

/** A downloadable local file offered to the user. */
public record DownloadLink(String source, String url, String type, Long size) {
}
