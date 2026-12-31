package com.waymate.service.outbox;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.waymate.service.common.AfterCommit;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Messages that must reach Kafka if, and only if, the current transaction is committed.
 *
 * <p>Sending to Kafka directly inside a transaction could announce a change that is rolled back afterwards;
 * sending after the commit would lose the message when the server stops in between.
 */
@Component
@RequiredArgsConstructor
public class Outbox {

	private final JdbcClient jdbc;
	private final ObjectMapper objectMapper;
	private final OutboxRelay relay;

	/** @param key messages with the same key arrive in the order in which they were added */
	@Transactional(propagation = Propagation.MANDATORY)
	public void add(String topic, String key, Object message) {
		jdbc.sql("insert into outbox (id, topic, event_key, payload) values (?, ?, ?, ?)")
			.params(UUID.randomUUID(), topic, key, json(message))
			.update();
		AfterCommit.run(relay::wake);
	}

	private String json(Object message) {
		try {
			return objectMapper.writeValueAsString(message);
		} catch (JsonProcessingException e) {
			throw new IllegalArgumentException("Message cannot be written as JSON", e);
		}
	}
}
