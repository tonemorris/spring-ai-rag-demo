package com.example.rag.export;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class TransactionCsvTest {

	/** Made-up figures, not from a real account. */
	private static final String TEXT = "1/5 Rollover $1,000.00 $10.00 100.000 beginning 50.000 total 150.000";

	private static final Transaction GOOD = new Transaction("1/5", "Example Fund", "1", "Investor", "Rollover",
			"$1,000.00", "$10.00", "50.000", "100.000", "150.000", "1");

	@Test
	void passesAConsistentRowAndFlagsItsRepeat() {
		TransactionCsv table = new TransactionCsv();

		table.add("a.pdf", TEXT, GOOD);
		table.add("b.pdf", TEXT, GOOD);

		assertThat(table.csv().split("\n")).hasSize(3);
		assertThat(table.csv().split("\n")[1]).endsWith("\"OK\"");
		assertThat(table.csv().split("\n")[2]).contains("possible duplicate");
		assertThat(table.flagged()).isEqualTo(1);
	}

	@Test
	void flagsNumbersThatAreWrongOrInvented() {
		TransactionCsv table = new TransactionCsv();

		table.add("a.pdf", TEXT, new Transaction("1/5", "Example Fund", "1", "Investor", "Rollover", "$999.00",
				"$10.00", "50.000", "100.000", "175.000", "1"));

		assertThat(table.csv()).contains("$999.00 is not in the file", "share balance does not add up",
				"amount does not match");
	}

}
