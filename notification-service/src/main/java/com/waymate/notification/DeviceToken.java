package com.waymate.notification;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;
import lombok.experimental.SuperBuilder;

/**
 * Push address of one phone. The token is the id, so when another account signs in on the same phone the
 * row moves to that account and the previous user stops receiving notifications there.
 */
@Entity
@Table(name = "device_tokens")
@Getter
@Setter
@ToString(callSuper = true)
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder
public class DeviceToken extends BaseModel {

	@Id
	@Column(name = "token")
	private String token;

	@Column(name = "user_id")
	private UUID userId;

	@Column(name = "platform")
	private String platform;
}
