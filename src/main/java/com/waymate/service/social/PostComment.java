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
 * PostComment entity.
 * Represents a comment on a rider's social post.
 */
@Entity
@Table(name = "post_comments")
@Getter
@Setter
@ToString(callSuper = true)
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder
public class PostComment extends BaseModel {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	@Column(name = "id")
	private UUID id;

	@Column(name = "post_id")
	private UUID postId;

	@Column(name = "author_id")
	private UUID authorId;

	@Column(name = "author_name")
	private String authorName;

	@Column(name = "author_avatar")
	private String authorAvatar;

	@Column(name = "content")
	private String content;

	@Column(name = "parent_id")
	private UUID parentId;

	@Column(name = "root_comment_id")
	private UUID rootCommentId;

	@Column(name = "reply_to_user_id")
	private UUID replyToUserId;

	@Column(name = "reply_to_user_name")
	private String replyToUserName;

	@Column(name = "like_count")
	@Builder.Default
	private Long likeCount = 0L;

	@ElementCollection(fetch = FetchType.EAGER)
	@CollectionTable(name = "post_comment_likes", joinColumns = @JoinColumn(name = "comment_id"))
	@Column(name = "user_id")
	@Builder.Default
	private Set<UUID> likedByUserIds = new HashSet<>();
}
