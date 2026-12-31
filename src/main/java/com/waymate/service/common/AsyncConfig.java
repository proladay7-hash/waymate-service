package com.waymate.service.common;

import java.util.concurrent.Executor;
import java.util.concurrent.ThreadPoolExecutor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * Bounded pools for work that must not block request threads. Pools are separate so that a slow AI
 * answer or a slow map-data provider can never delay an SOS push notification.
 */
@Configuration
@EnableAsync
public class AsyncConfig {

	public static final String PUSH_EXECUTOR = "pushExecutor";
	public static final String AI_EXECUTOR = "aiExecutor";
	public static final String OUTBOX_EXECUTOR = "outboxExecutor";
	public static final String SOS_EXECUTOR = "sosExecutor";
	public static final String TRAFFIC_EXECUTOR = "trafficExecutor";

	@Bean(PUSH_EXECUTOR)
	public Executor pushExecutor() {
		return pool("push-", 4, 8, 1000);
	}

	@Bean(AI_EXECUTOR)
	public Executor aiExecutor() {
		return pool("ai-", 2, 4, 100);
	}

	/** One thread: messages leave in the order in which they were stored. */
	@Bean(OUTBOX_EXECUTOR)
	public Executor outboxExecutor() {
		return pool("outbox-", 1, 1, 10);
	}

	@Bean(SOS_EXECUTOR)
	public Executor sosExecutor() {
		return pool("sos-", 2, 4, 100);
	}

	@Bean(TRAFFIC_EXECUTOR)
	public Executor trafficExecutor() {
		return pool("traffic-", 2, 2, 200);
	}

	private Executor pool(String prefix, int core, int max, int queue) {
		ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
		executor.setThreadNamePrefix(prefix);
		executor.setCorePoolSize(core);
		executor.setMaxPoolSize(max);
		executor.setQueueCapacity(queue);
		// When saturated the caller does the work itself: slower, but nothing is silently dropped.
		executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
		executor.setWaitForTasksToCompleteOnShutdown(true);
		executor.setAwaitTerminationSeconds(10);
		executor.initialize();
		return executor;
	}
}
