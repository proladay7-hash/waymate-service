package com.waymate.service.chat;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.io.Serializable;
import java.util.List;
import java.util.Map;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Event payload distributed across all WayMate server instances via Redis Pub/Sub.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class ChatPubSubEvent implements Serializable {

	private static final long serialVersionUID = 1L;

	/**
	 * Event type: NEW_MESSAGE, USER_TYPING, MESSAGE_STATUS, AI_TYPING, SOS_ALERT, USER_EVENT
	 */
	private String type;

	/**
	 * Target chat room ID
	 */
	private String roomId;

	/**
	 * Session ID that originated this event (optional, for echo cancellation)
	 */
	private String senderSessionId;

	/**
	 * Recipients if type is USER_EVENT or SOS_ALERT
	 */
	private List<String> targetUserIds;

	/**
	 * Message object if type is NEW_MESSAGE
	 */
	private Message message;

	/**
	 * Generic payload map for other WebSocket notifications
	 */
	private Map<String, Object> payload;
}
