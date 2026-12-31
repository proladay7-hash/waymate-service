package com.waymate.service.identity;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * What the other modules may ask about accounts. Everything else of {@link UserRepository} is private to this
 * module, so accounts can move to a service of their own by implementing this interface with calls to it.
 */
public interface RiderDirectory {

	Optional<User> findById(UUID id);

	List<User> findProfilesByIds(Collection<UUID> ids);

	/** Which of these accounts exist. */
	Set<UUID> findExistingIds(Collection<UUID> ids);

	/** By part of the name, or by the complete email: partial matches would let anyone discover addresses. */
	List<User> searchUsers(String query);

	void updateLocation(UUID id, double latitude, double longitude);

	/** Riders to alert about an SOS: those inside the rectangle, plus those whose position is not known. */
	List<User> findSosCandidates(UUID senderId, double south, double west, double north, double east);
}
