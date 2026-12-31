package com.waymate.service.chat;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

/** Redis Pub/Sub channel that carries chat and live events between all server instances. */
@Configuration
public class ChatRedisConfig {

	public static final String CHAT_CHANNEL_TOPIC = "waymate:chat:events";

	@Bean
	public ChannelTopic chatChannelTopic() {
		return new ChannelTopic(CHAT_CHANNEL_TOPIC);
	}

	@Bean
	public RedisMessageListenerContainer redisMessageListenerContainer(
		RedisConnectionFactory connectionFactory,
		RedisChatSubscriber subscriber,
		ChannelTopic chatChannelTopic
	) {
		RedisMessageListenerContainer container = new RedisMessageListenerContainer();
		container.setConnectionFactory(connectionFactory);
		container.addMessageListener(subscriber, chatChannelTopic);
		return container;
	}
}
