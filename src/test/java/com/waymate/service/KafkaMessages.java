package com.waymate.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.waymate.service.notification.Topics;
import com.waymate.service.outbox.OutboxRelay;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.StreamSupport;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaAdmin;

/** Stands in for notification-service: collects what this server sends to Kafka. */
@TestConfiguration
class KafkaMessages {

	private record Received(String topic, String eventId, JsonNode body) {
	}

	private final ObjectMapper json = new ObjectMapper();
	private final List<Received> received = new CopyOnWriteArrayList<>();

	@Bean
	KafkaAdmin.NewTopics topics() {
		return new KafkaAdmin.NewTopics(new NewTopic(Topics.NOTIFICATION_URGENT, 3, (short) 1),
			new NewTopic(Topics.NOTIFICATION_REQUESTED, 3, (short) 1), new NewTopic(Topics.PUSH_REQUESTED, 3, (short) 1));
	}

	@KafkaListener(topics = {Topics.NOTIFICATION_URGENT, Topics.NOTIFICATION_REQUESTED, Topics.PUSH_REQUESTED},
		groupId = "test-#{T(java.util.UUID).randomUUID()}", properties = "auto.offset.reset=earliest")
	void on(ConsumerRecord<String, String> message) throws JsonProcessingException {
		received.add(new Received(message.topic(), new String(message.headers().lastHeader(OutboxRelay.EVENT_ID).value()),
			json.readTree(message.value())));
	}

	long notificationsFor(UUID userId, String topic) {
		return received.stream().filter(r -> r.topic().equals(topic))
			.filter(r -> StreamSupport.stream(r.body().path("recipients").spliterator(), false)
				.anyMatch(recipient -> recipient.path("userId").asText().equals(userId.toString())))
			.map(Received::eventId).distinct().count();
	}

	List<JsonNode> pushesFor(UUID roomId) {
		return received.stream().filter(r -> r.topic().equals(Topics.PUSH_REQUESTED)).map(Received::body)
			.filter(body -> body.path("data").path("roomId").asText().equals(roomId.toString())).toList();
	}
}
