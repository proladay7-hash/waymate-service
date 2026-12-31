package com.waymate.service.social;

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
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;
import lombok.experimental.SuperBuilder;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Post entity.
 * Represents community social posts by riders and drivers, with rich media, location tags, and linked trips.
 */
@Entity
@Table(name = "posts")
@Getter
@Setter
@ToString(callSuper = true)
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder
public class Post extends BaseModel {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	@Column(name = "id")
	private UUID id;

	@Column(name = "author_id")
	private UUID authorId;

	@Column(name = "author_name")
	private String authorName;

	@Column(name = "author_avatar")
	private String authorAvatar;

	@Column(name = "content")
	private String content;

	@JdbcTypeCode(SqlTypes.ARRAY)
	@Column(name = "media_urls")
	@Builder.Default
	private List<String> mediaUrls = new ArrayList<>();

	@Column(name = "trip_id")
	private String tripId;

	@Column(name = "location_name")
	private String locationName;

	@Column(name = "like_count")
	@Builder.Default
	private Long likeCount = 0L;

	@Column(name = "comment_count")
	@Builder.Default
	private Long commentCount = 0L;

	@Column(name = "share_count")
	@Builder.Default
	private Long shareCount = 0L;

	@ElementCollection(fetch = FetchType.EAGER)
	@CollectionTable(name = "post_likes", joinColumns = @JoinColumn(name = "post_id"))
	@Column(name = "user_id")
	@Builder.Default
	private Set<UUID> likedByUserIds = new HashSet<>();
}
