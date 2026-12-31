package com.waymate.notification;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;
import lombok.experimental.SuperBuilder;

/**
 * Notification entity.
 * Represents alerts and notifications for chat messages, post reactions (like/comment/share), and emergency SOS.
 */
@Entity
@Table(name = "notifications")
@Getter
@Setter
@ToString(callSuper = true)
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder
public class Notification extends BaseModel {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	@Column(name = "id")
	private UUID id;

	@Column(name = "user_id")
	private UUID userId;

	@Column(name = "title")
	private String title;

	@Column(name = "content")
	private String content;

	@Column(name = "type")
	private String type; // SOS, CHAT_MESSAGE, POST_LIKE, POST_COMMENT, POST_SHARE, SYSTEM

	@Column(name = "sender_id")
	private UUID senderId;

	@Column(name = "sender_name")
	private String senderName;

	@Column(name = "sender_avatar")
	private String senderAvatar;

	@Column(name = "reference_id")
	private String referenceId; // e.g. postId, roomId, sosId

	@Column(name = "metadata_json")
	private String metadataJson;

	@Column(name = "is_read")
	@Builder.Default
	private Boolean isRead = false;

	public boolean isRead() {
		return Boolean.TRUE.equals(isRead);
	}
}
