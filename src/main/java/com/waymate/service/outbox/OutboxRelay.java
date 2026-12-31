package com.waymate.service.outbox;

import com.waymate.service.common.AsyncConfig;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.errors.RecordTooLargeException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Sends the messages of the {@link Outbox} to Kafka, in order, and removes each one only after Kafka has it.
 *
 * <p>While Kafka is down the messages wait in the database. When the server stops between sending and removing,
 * a message is sent twice, which is why every message has the header {@value #EVENT_ID}: receivers skip the ids
 * they already handled.
 */
@Component
@Slf4j
public class OutboxRelay {

	public static final String EVENT_ID = "eventId";
	private static final int BATCH = 100;
	private static final Duration PAUSE_AFTER_FAILURE = Duration.ofSeconds(5);
	/** Any number that no other code uses for an advisory lock. */
	private static final long LOCK = 7_203_114_001L;

	private record Row(UUID id, String topic, String eventKey, String payload) {
	}

	private final JdbcClient jdbc;
	private final KafkaTemplate<String, String> kafka;
	private final TransactionTemplate transaction;
	private final Executor executor;
	private final AtomicBoolean queued = new AtomicBoolean();
	private volatile Instant pausedUntil = Instant.MIN;
	private volatile boolean failing;

	public OutboxRelay(JdbcClient jdbc, KafkaTemplate<String, String> kafka, TransactionTemplate transaction,
	                   @Qualifier(AsyncConfig.OUTBOX_EXECUTOR) Executor executor) {
		this.jdbc = jdbc;
		this.kafka = kafka;
		this.transaction = transaction;
		this.executor = executor;
	}

	/** Sends soon, on another thread. Also runs by itself, for messages that were left by a stopped server. */
	@Scheduled(fixedDelay = 1000)
	public void wake() {
		if (Instant.now().isAfter(pausedUntil) && queued.compareAndSet(false, true)) {
			executor.execute(() -> {
				// Before reading: a message committed from now on queues the next run.
				queued.set(false);
				run();
			});
		}
	}

	private void run() {
		try {
			boolean more = true;
			while (more) {
				more = Boolean.TRUE.equals(transaction.execute(status -> sendBatch()));
			}
		} catch (Exception e) {
			pausedUntil = Instant.now().plus(PAUSE_AFTER_FAILURE);
			log.error("Outbox could not be read", e);
		}
	}

	/** @return whether there may be more to send right away */
	private boolean sendBatch() {
		// One server at a time, otherwise two could overtake each other and mix up the order.
		if (!jdbc.sql("select pg_try_advisory_xact_lock(?)").param(LOCK).query(Boolean.class).single()) {
			return false;
		}
		List<Row> rows = jdbc.sql("select id, topic, event_key, payload from outbox order by seq limit " + BATCH)
			.query(Row.class).list();
		for (Row row : rows) {
			if (!send(row)) {
				// What was already sent is still removed by the commit.
				return false;
			}
			jdbc.sql("delete from outbox where id = ?").param(row.id()).update();
		}
		return rows.size() == BATCH;
	}

	private boolean send(Row row) {
		ProducerRecord<String, String> message = new ProducerRecord<>(row.topic(), row.eventKey(), row.payload());
		message.headers().add(EVENT_ID, row.id().toString().getBytes(StandardCharsets.UTF_8));
		try {
			kafka.send(message).get(10, TimeUnit.SECONDS);
			if (failing) {
				failing = false;
				log.info("Kafka is reachable again, sending what was waiting");
			}
			return true;
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return false;
		} catch (Exception e) {
			Throwable cause = NestedExceptionUtils.getMostSpecificCause(e);
			if (cause instanceof RecordTooLargeException) {
				// Would never succeed and would hold up everything behind it.
				log.error("Dropped message {} for {}: {}", row.id(), row.topic(), cause.getMessage());
				return true;
			}
			pausedUntil = Instant.now().plus(PAUSE_AFTER_FAILURE);
			if (!failing) {
				failing = true;
				log.error("Kafka is not reachable, messages wait in the outbox: {}", cause.toString());
			}
			return false;
		}
	}
}
