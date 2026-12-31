package com.waymate.service.common;

import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Lets only one transaction at a time work on a pair of riders. A row lock cannot do that while the row, such as
 * their friendship or chat, does not exist yet.
 */
@Repository
@RequiredArgsConstructor
public class PairLock {

	private final JdbcTemplate jdbc;

	/** Waits for the pair, whichever of the two comes first, and releases it at the end of the transaction. */
	@Transactional(propagation = Propagation.MANDATORY)
	public void acquire(String purpose, UUID a, UUID b) {
		jdbc.query("select pg_advisory_xact_lock(hashtextextended(?, 0))", (RowCallbackHandler) row -> { },
			purpose + ":" + key(a, b));
	}

	/** The same text for (a, b) and (b, a). */
	public static String key(UUID a, UUID b) {
		String first = a.toString();
		String second = b.toString();
		return first.compareTo(second) < 0 ? first + ":" + second : second + ":" + first;
	}
}
