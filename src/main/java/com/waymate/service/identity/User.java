package com.waymate.service.identity;

import com.waymate.service.common.BaseModel;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;
import lombok.experimental.SuperBuilder;
import org.hibernate.annotations.DynamicUpdate;

/**
 * User entity.
 * Represents registered riders and members in the WayMate ecosystem.
 */
@Entity
@DynamicUpdate // Only changed columns: a login must not write back an old position or password
@Table(name = "users")
@Getter
@Setter
@ToString(callSuper = true)
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder
public class User extends BaseModel {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	@Column(name = "id")
	private UUID id;

	@Column(name = "name")
	private String name;

	@Column(name = "email")
	private String email;

	@Column(name = "password")
	@ToString.Exclude
	private String password;

	@Column(name = "avatar")
	private String avatar;

	@Column(name = "point")
	@Builder.Default
	private Long point = 0L;

	@Column(name = "phone_number")
	private String phoneNumber;

	@Column(name = "bio")
	private String bio;

	@Column(name = "date_of_birth")
	private LocalDate dateOfBirth;

	@Column(name = "role")
	@Builder.Default
	private String role = "USER";

	@Column(name = "status")
	@Builder.Default
	private String status = "ACTIVE";

	@Column(name = "last_login")
	private Instant lastLogin;

	@Column(name = "latitude")
	private Double latitude;

	@Column(name = "longitude")
	private Double longitude;
}
