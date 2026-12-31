package com.waymate.service.chat;

import com.waymate.service.common.BaseModel;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;
import lombok.experimental.SuperBuilder;

/**
 * Message entity.
 * Represents a chat message in a direct or group conversation.
 * Supports rich media (photo, video), location sharing, trip sharing, and AI assistant answers.
 */
@Entity
@Table(name = "messages")
@Getter
@Setter
@ToString(callSuper = true)
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder
public class Message extends BaseModel {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	@Column(name = "id")
	private UUID id;

	@Column(name = "room_id")
	private UUID roomId;

	@Column(name = "sender_id")
	private UUID senderId;

	@Column(name = "sender_name")
	private String senderName;

	@Column(name = "sender_avatar")
	private String senderAvatar;

	@Column(name = "content")
	private String content;

	/**
	 * Message types:
	 * - TEXT: Plain text
	 * - IMAGE: Picture attachment
	 * - VIDEO: Video clip attachment
	 * - LOCATION: GPS location card
	 * - TRIP: Route / Trip card
	 * - AI_RESPONSE: Answer from @WayMate AI Assistant
	 */
	@Column(name = "type")
	@Builder.Default
	private String type = "TEXT";

	@Column(name = "media_url")
	private String mediaUrl;

	/**
	 * Extra metadata for rich items in JSON format:
	 * e.g. for LOCATION: {"lat": 11.94, "lng": 108.45, "address": "Da Lat"}
	 * e.g. for TRIP: {"tripId": "trip-1", "title": "Da Lat Loop", "distanceKm": 310}
	 */
	@Column(name = "metadata_json")
	private String metadataJson;

	/**
	 * Message status:
	 * - SENT: Dispatched to server
	 * - DELIVERED: Reached recipient device(s)
	 * - READ: Viewed by recipient(s)
	 */
	@Column(name = "status")
	@Builder.Default
	private String status = "SENT";

	@ElementCollection(fetch = FetchType.EAGER)
	@CollectionTable(name = "message_reads", joinColumns = @JoinColumn(name = "message_id"))
	@Column(name = "user_id")
	@Builder.Default
	private Set<UUID> readByUserIds = new HashSet<>();
}
