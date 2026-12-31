package com.waymate.notification;


import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Remembers which messages were handled, because Kafka may deliver one more than once. */
@Component
@RequiredArgsConstructor
public class ProcessedEvents {

	private final JdbcClient jdbc;

	/**
	 * Must be part of the transaction that handles the message: if that fails, the message counts as not handled.
	 *
	 * @return {@code false} when the message was handled before
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	public boolean isNew(UUID eventId) {
		return jdbc.sql("insert into processed_events (event_id) values (?) on conflict do nothing").param(eventId).update() == 1;
	}

	/** Kafka keeps messages for 7 days, so older ids can never come back. */
	@Scheduled(fixedDelay = 6 * 3_600_000L, initialDelay = 60_000L)
	@Transactional
	public void forgetOld() {
		jdbc.sql("delete from processed_events where handled_at < now() - interval '14 days'").update();
	}
}
