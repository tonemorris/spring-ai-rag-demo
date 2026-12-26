package com.example.rag.export;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Checks extracted transactions and writes the CSV. No model is involved here. */
public class TransactionCsv {

	private static final String HEADER = row("Source File", "Page", "Date", "Fund Name", "Fund Number",
			"Share Class", "Transaction", "Amount", "Share Price", "Beginning Shares", "Shares Transacted",
			"Total Shares Owned", "Status");

	private static final BigDecimal SHARE_TOLERANCE = new BigDecimal("0.001");

	private final List<String> rows = new ArrayList<>();

	private final Set<String> seen = new HashSet<>();

	private int flagged;

	public void add(String file, String sourceText, Transaction t) {
		List<String> problems = new ArrayList<>();
		String plain = sourceText.replace(",", "");
		Stream.of(t.amount(), t.sharePrice(), t.beginningShares(), t.sharesTransacted(), t.totalShares())
			.filter(value -> value != null && !value.isBlank())
			.filter(value -> !appearsIn(plain, value))
			.forEach(value -> problems.add(value + " is not in the file"));

		BigDecimal amount = number(t.amount());
		BigDecimal price = number(t.sharePrice());
		BigDecimal before = number(t.beginningShares());
		BigDecimal moved = number(t.sharesTransacted());
		BigDecimal total = number(t.totalShares());
		if (before == null || moved == null || total == null) {
			problems.add("share balance not checked");
		}
		else if (before.add(moved).subtract(total).abs().compareTo(SHARE_TOLERANCE) > 0) {
			problems.add("share balance does not add up");
		}
		if (amount == null || price == null || moved == null) {
			problems.add("amount not checked");
		}
		else {
			BigDecimal expected = price.multiply(moved).abs();
			// Fund shares are printed to three decimals, so only a few cents of rounding is expected.
			if (expected.subtract(amount.abs()).abs().compareTo(new BigDecimal("0.05")) > 0) {
				problems.add("amount does not match price x shares");
			}
		}
		// Flag rather than delete: two identical transactions can both be real.
		String key = Stream.of(t.date(), t.fundNumber(), t.type(), t.amount(), t.sharesTransacted())
			.map(value -> Objects.toString(value, "").strip().toLowerCase())
			.collect(Collectors.joining("|"));
		if (!this.seen.add(key)) {
			problems.add("possible duplicate");
		}
		if (!problems.isEmpty()) {
			this.flagged++;
		}
		this.rows.add(row(file, t.page(), t.date(), t.fundName(), t.fundNumber(), t.shareClass(), t.type(),
				t.amount(), t.sharePrice(), t.beginningShares(), t.sharesTransacted(), t.totalShares(),
				problems.isEmpty() ? "OK" : "REVIEW: " + String.join("; ", problems)));
	}

	/** Puts a file that produced nothing into the download, so it isn't silently missing. */
	public void addFailure(String file, String reason) {
		this.flagged++;
		this.rows.add(row(file, "", "", "", "", "", "", "", "", "", "", "", "REVIEW: " + reason));
	}

	public int size() {
		return this.rows.size();
	}

	public int flagged() {
		return this.flagged;
	}

	public String csv() {
		return HEADER + "\n" + String.join("\n", this.rows);
	}

	private static boolean appearsIn(String text, String value) {
		String digits = value.replaceAll("[^0-9.]", "");
		return !digits.isEmpty()
				&& Pattern.compile("(?<![0-9.])" + Pattern.quote(digits) + "(?![0-9]|\\.[0-9])").matcher(text).find();
	}

	private static BigDecimal number(String value) {
		if (value == null) {
			return null;
		}
		String clean = value.replaceAll("[$,\\s]", "");
		if (clean.startsWith("(") && clean.endsWith(")")) {
			clean = "-" + clean.substring(1, clean.length() - 1);
		}
		try {
			return new BigDecimal(clean);
		}
		catch (NumberFormatException ex) {
			return null;
		}
	}

	private static String row(String... values) {
		return Stream.of(values).map(TransactionCsv::cell).collect(Collectors.joining(","));
	}

	private static String cell(String value) {
		String text = Objects.toString(value, "").replaceAll("\\R", " ").strip();
		// Stop spreadsheet programs from running document text as a formula.
		if (text.startsWith("=") || text.startsWith("+") || text.startsWith("@")) {
			text = "'" + text;
		}
		return "\"" + text.replace("\"", "\"\"") + "\"";
	}

}
