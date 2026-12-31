package com.waymate.service.social;

import com.waymate.service.identity.RiderDirectory;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Counters of a post in the database. A class of its own because {@code @Transactional} only works on calls from
 * another bean. Every method locks the post first, so changes at the same moment add up.
 */
@Service
@RequiredArgsConstructor
public class PostCounterStore {

	private final PostRepository postRepository;
	private final RiderDirectory riders;

	/** Replaces the stored counters with the live ones. */
	@Transactional
	public void save(UUID postId, long likes, long shares, long comments, Set<UUID> likedBy) {
		postRepository.findByIdForUpdate(postId).ifPresent(post -> {
			post.setLikeCount(likes);
			post.setShareCount(shares);
			post.setCommentCount(comments);
			// Changed in place, so that only the differences are written.
			Set<UUID> stored = post.getLikedByUserIds();
			stored.retainAll(likedBy);
			Set<UUID> added = new HashSet<>(likedBy);
			added.removeAll(stored);
			if (!added.isEmpty()) {
				stored.addAll(riders.findExistingIds(added));
			}
		});
	}

	/** @return the post after the change; look for the user in its likes to see whether it is liked now */
	@Transactional
	public Post toggleLike(UUID postId, UUID userId) {
		Post post = lock(postId);
		boolean liked = post.getLikedByUserIds().add(userId);
		if (!liked) {
			post.getLikedByUserIds().remove(userId);
		}
		post.setLikeCount(Math.max(0, post.getLikeCount() + (liked ? 1 : -1)));
		return post;
	}

	@Transactional
	public Post increment(UUID postId, int comments, int shares) {
		Post post = lock(postId);
		post.setCommentCount(post.getCommentCount() + comments);
		post.setShareCount(post.getShareCount() + shares);
		return post;
	}

	private Post lock(UUID postId) {
		return postRepository.findByIdForUpdate(postId)
			.orElseThrow(() -> new IllegalArgumentException("Post not found with id: " + postId));
	}
}
