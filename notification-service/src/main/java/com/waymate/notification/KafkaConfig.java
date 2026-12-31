package com.waymate.notification;


import java.util.stream.Stream;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.util.backoff.BackOff;
import org.springframework.util.backoff.ExponentialBackOff;
import org.springframework.util.backoff.FixedBackOff;

@Configuration
@Slf4j
public class KafkaConfig {

	private static final int PARTITIONS = 3;

	/** The replication factor is that of the cluster: 1 on a single local broker, usually 3 in production. */
	@Bean
	public KafkaAdmin.NewTopics topics() {
		return new KafkaAdmin.NewTopics(Stream.of(Messages.URGENT, Messages.REQUESTED, Messages.PUSH)
			.flatMap(topic -> Stream.of(topic, topic + Messages.FAILED_SUFFIX))
			.map(topic -> TopicBuilder.name(topic).partitions(PARTITIONS).build())
			.toArray(NewTopic[]::new));
	}

	/**
	 * While the database is down, a message waits and is tried again until it works. Any other failure is a
	 * problem of the message itself: after three more tries it moves to the "-dlt" topic, so it does not hold up
	 * the ones behind it and can still be looked at.
	 */
	@Bean
	public DefaultErrorHandler kafkaErrorHandler(KafkaTemplate<String, String> kafka) {
		DeadLetterPublishingRecoverer toFailedTopic = new DeadLetterPublishingRecoverer(kafka);
		DefaultErrorHandler handler = new DefaultErrorHandler((message, e) -> {
			log.error("Message {}-{}@{} could not be handled and is moved to {}{}", message.topic(), message.partition(),
				message.offset(), message.topic(), Messages.FAILED_SUFFIX, e);
			toFailedTopic.accept(message, e);
		});
		handler.setBackOffFunction((message, e) -> isDatabaseDown(e) ? patient() : new FixedBackOff(1000, 3));
		handler.addNotRetryableExceptions(IllegalArgumentException.class);
		return handler;
	}

	private static BackOff patient() {
		ExponentialBackOff backOff = new ExponentialBackOff(1000, 2);
		backOff.setMaxInterval(15_000);
		return backOff;
	}

	static boolean isDatabaseDown(Throwable e) {
		for (Throwable cause = e; cause != null; cause = cause.getCause()) {
			if (cause instanceof CannotCreateTransactionException || cause instanceof DataAccessResourceFailureException
				|| cause instanceof TransientDataAccessException) {
				return true;
			}
		}
		return false;
	}
}
