package com.waymate.service.common;

import jakarta.persistence.Column;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.MappedSuperclass;
import java.time.Instant;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.SuperBuilder;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

/**
 * Base of most entities, providing auditing and soft-delete properties.
 */
@MappedSuperclass
@EntityListeners(AuditingEntityListener.class)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder(toBuilder = true)
public abstract class BaseModel {

	@CreatedDate
	@Column(name = "created_at", updatable = false)
	@Builder.Default
	private Instant createdAt = Instant.now();

	@LastModifiedDate
	@Column(name = "updated_at")
	@Builder.Default
	private Instant updatedAt = Instant.now();

	@Column(name = "is_deleted")
	@Builder.Default
	private Boolean isDeleted = false;
}
