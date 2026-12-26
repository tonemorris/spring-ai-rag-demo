package com.example.rag.export;

/** One transaction as the model read it. Numbers stay as text until Java checks them. */
public record Transaction(String date, String fundName, String fundNumber, String shareClass, String type,
		String amount, String sharePrice, String beginningShares, String sharesTransacted, String totalShares,
		String page) {
}
