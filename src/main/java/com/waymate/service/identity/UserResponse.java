package com.waymate.service.identity;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class UserResponse {

	private UUID id;
	private String name;
	private String email;
	private String avatar;
	private Long point;
	private String phoneNumber;
	private String bio;
	private LocalDate dateOfBirth;
	private String role;
	private String status;
	private Instant lastLogin;
	private Instant createdAt;
	private Instant updatedAt;
	private Double latitude;
	private Double longitude;

	/** What other riders may see: no email, phone number, birthday, position or account state. */
	public static UserResponse publicProfile(User user) {
		if (user == null) {
			return null;
		}
		return UserResponse.builder()
			.id(user.getId())
			.name(user.getName())
			.avatar(user.getAvatar())
			.point(user.getPoint())
			.bio(user.getBio())
			.role(user.getRole())
			.createdAt(user.getCreatedAt())
			.build();
	}

	/** The complete account. Only for the rider it belongs to. */
	public static UserResponse fromUser(User user) {
		if (user == null) {
			return null;
		}
		return UserResponse.builder()
			.id(user.getId())
			.name(user.getName())
			.email(user.getEmail())
			.avatar(user.getAvatar())
			.point(user.getPoint())
			.phoneNumber(user.getPhoneNumber())
			.bio(user.getBio())
			.dateOfBirth(user.getDateOfBirth())
			.role(user.getRole())
			.status(user.getStatus())
			.lastLogin(user.getLastLogin())
			.latitude(user.getLatitude())
			.longitude(user.getLongitude())
			.createdAt(user.getCreatedAt())
			.updatedAt(user.getUpdatedAt())
			.build();
	}
}