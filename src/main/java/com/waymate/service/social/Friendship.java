package com.waymate.service.social;

import com.waymate.service.common.BaseModel;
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
 * Friendship entity.
 * Represents friend connection and requests between riders.
 */
@Entity
@Table(name = "friendships")
@Getter
@Setter
@ToString(callSuper = true)
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder
public class Friendship extends BaseModel {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	@Column(name = "id")
	private UUID id;

	@Column(name = "user1_id")
	private UUID user1Id;

	@Column(name = "user2_id")
	private UUID user2Id;

	/**
	 * Status:
	 * - PENDING: Friend request sent
	 * - ACCEPTED: Mutual friends
	 */
	@Column(name = "status")
	@Builder.Default
	private String status = "PENDING";

	@Column(name = "action_user_id")
	private UUID actionUserId;
}
