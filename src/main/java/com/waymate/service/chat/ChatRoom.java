package com.waymate.service.chat;

import com.fasterxml.jackson.annotation.JsonIgnore;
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
import jakarta.persistence.Transient;
import java.time.Instant;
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
 * ChatRoom entity.
 * Supports both 1-on-1 direct conversations and multi-user group chats.
 */
@Entity
@Table(name = "chat_rooms")
@Getter
@Setter
@ToString(callSuper = true)
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder(toBuilder = true)
public class ChatRoom extends BaseModel {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	@Column(name = "id")
	private UUID id;

	@Column(name = "name")
	private String name;

	@Column(name = "type")
	@Builder.Default
	private String type = "DIRECT"; // "DIRECT" or "GROUP"

	@Column(name = "avatar")
	private String avatar;

	@Column(name = "created_by")
	private UUID createdById;

	/** Both member ids of a direct chat in a fixed order: the database allows one room per pair. */
	@JsonIgnore
	@Column(name = "direct_key")
	private String directKey;

	@Column(name = "last_message_content")
	private String lastMessageContent;

	@Column(name = "last_message_sender")
	private String lastMessageSender;

	@Column(name = "last_message_time")
	private Instant lastMessageTime;

	@ElementCollection(fetch = FetchType.EAGER)
	@CollectionTable(name = "chat_room_members", joinColumns = @JoinColumn(name = "room_id"))
	@Column(name = "user_id")
	@Builder.Default
	private Set<UUID> memberIds = new HashSet<>();

	@Transient
	@Builder.Default
	private Integer unreadCount = 0;
}
