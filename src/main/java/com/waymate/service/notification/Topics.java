package com.waymate.service.notification;

/** Kafka topics this service writes to. notification-service creates and reads them. */
public final class Topics {

	public static final String NOTIFICATION_URGENT = "waymate.notification.urgent";
	public static final String NOTIFICATION_REQUESTED = "waymate.notification.requested";
	public static final String PUSH_REQUESTED = "waymate.push.requested";

	private Topics() {
	}
}
