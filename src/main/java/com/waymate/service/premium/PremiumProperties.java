package com.waymate.service.premium;

import java.util.ArrayList;
import java.util.List;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Settings under {@code waymate.premium}: plans, receiving bank account and webhook credentials. */
@Data
@ConfigurationProperties(prefix = "waymate.premium")
public class PremiumProperties {

	/** false: traffic warnings are free for everyone. true: they need a paid plan. */
	private boolean requiredForTraffic = false;

	/** Lets an order be marked as paid without money, for local testing. Must stay false in production. */
	private boolean devMode = false;

	/** Minutes during which the app shows an order as payable. */
	private int orderTtlMinutes = 30;

	private List<Plan> plans = new ArrayList<>(List.of(
		new Plan("MONTHLY", "Premium 1 tháng", 29_000, 30),
		new Plan("YEARLY", "Premium 12 tháng", 290_000, 365)
	));

	private Bank bank = new Bank();
	private Sepay sepay = new Sepay();

	/** One purchasable plan; the price is in VND. */
	public record Plan(String id, String name, long price, int days) {
	}

	@Data
	public static class Bank {
		/** Bank short name or BIN as listed by VietQR, for example "MBBank" or "970422". */
		private String code = "";
		private String accountNumber = "";
		private String accountName = "";

		public boolean isConfigured() {
			return !code.isBlank() && !accountNumber.isBlank();
		}
	}

	@Data
	public static class Sepay {
		/** Secret of the HMAC-SHA256 webhook signature. Preferred over {@link #apiKey}. */
		private String webhookSecret = "";
		/** Value expected in "Authorization: Apikey ...". */
		private String apiKey = "";
	}
}
