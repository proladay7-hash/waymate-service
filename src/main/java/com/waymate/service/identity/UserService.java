package com.waymate.service.identity;

import com.waymate.service.common.ApiResponse;
import com.waymate.service.common.GeoUtils;
import com.waymate.service.identity.GoogleIdentityService.GoogleProfile;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Core business service for User account operations and authentication in WayMate.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class UserService {

	private final UserRepository userRepository;
	private final PasswordEncoder passwordEncoder;
	private final EmailService emailService;
	private final JwtService jwtService;
	private final OtpService otpService;

	/**
	 * Traditional User Signup.
	 * Registers a new user in the database and issues a signed JWT token valid for 1 day.
	 */
	@Transactional
	public AuthResponse signup(SignupRequest request) {
		String normalizedEmail = request.getEmail() != null ? request.getEmail().trim().toLowerCase() : "";
		if (normalizedEmail.isEmpty()) {
			throw new IllegalArgumentException("Email address is required");
		}
		if (userRepository.existsByEmail(normalizedEmail)) {
			throw new IllegalArgumentException("An account with this email already exists");
		}

		if (request.getPassword() == null || request.getPassword().length() < 6) {
			throw new IllegalArgumentException("Password must be at least 6 characters long");
		}

		User user = User.builder()
			.name(request.getName() != null && !request.getName().isBlank() ? request.getName().trim() : "Rider")
			.email(normalizedEmail)
			.password(passwordEncoder.encode(request.getPassword()))
			.avatar(request.getAvatar())
			.phoneNumber(request.getPhoneNumber())
			.bio(request.getBio())
			.dateOfBirth(request.getDateOfBirth())
			.role(Role.USER.name())
			.status(UserStatus.ACTIVE.name())
			.point(0L)
			.lastLogin(Instant.now())
			.build();

		User savedUser;
		try {
			savedUser = userRepository.saveAndFlush(user);
		} catch (DataIntegrityViolationException e) {
			// Somebody registered the same address between the check above and now.
			throw new IllegalArgumentException("An account with this email already exists", e);
		}
		String token = jwtService.generateToken(savedUser);
		log.info("Registered user {}", savedUser.getId());

		return AuthResponse.builder()
			.success(true)
			.message("Registration successful")
			.user(UserResponse.fromUser(savedUser))
			.token(token)
			.build();
	}

	/**
	 * Traditional User Signin.
	 * Authenticates email and BCrypt password and issues a 1-day JWT token.
	 */
	@Transactional
	public AuthResponse signIn(SigninRequest request) {
		String normalizedEmail = request.getEmail() != null ? request.getEmail().trim().toLowerCase() : "";
		User user = userRepository.findByEmail(normalizedEmail)
			.orElseThrow(() -> new IllegalArgumentException("Invalid email or password"));

		requireActive(user);
		if (user.getPassword() == null || request.getPassword() == null || !passwordEncoder.matches(request.getPassword(), user.getPassword())) {
			throw new IllegalArgumentException("Invalid email or password");
		}

		user.setLastLogin(Instant.now());
		User updatedUser = userRepository.save(user);
		String token = jwtService.generateToken(updatedUser);
		log.info("User logged in successfully: {}. JWT issued with 1-day expiration.", updatedUser.getEmail());

		return AuthResponse.builder()
			.success(true)
			.message("Login successful")
			.user(UserResponse.fromUser(updatedUser))
			.token(token)
			.build();
	}

	/**
	 * Signs in the account with the email that Google confirmed, and creates it on the first visit.
	 * Returns a 1-day JWT session token.
	 */
	@Transactional
	public AuthResponse googleLogin(GoogleProfile google) {
		String email = google.email().trim().toLowerCase();
		User user = userRepository.findByEmail(email).orElse(null);
		if (user != null) {
			requireActive(user);
			user.setLastLogin(Instant.now());
			// Sync avatar if existing user does not have one
			if ((user.getAvatar() == null || user.getAvatar().isBlank()) && google.picture() != null) {
				user.setAvatar(google.picture());
			}
			user = userRepository.save(user);
			log.info("Google login of existing user {}", user.getId());
		} else {
			user = userRepository.save(User.builder()
				.name(google.name() != null && !google.name().isBlank() ? google.name().trim() : email.split("@")[0])
				.email(email)
				.avatar(google.picture())
				.role(Role.USER.name())
				.status(UserStatus.ACTIVE.name())
				.point(0L)
				.lastLogin(Instant.now())
				.build());
			log.info("Created user {} via Google login", user.getId());
		}

		String token = jwtService.generateToken(user);

		return AuthResponse.builder()
			.success(true)
			.message("Google authentication successful")
			.user(UserResponse.fromUser(user))
			.token(token)
			.build();
	}

	private static void requireActive(User user) {
		if (Boolean.TRUE.equals(user.getIsDeleted())) {
			throw new IllegalStateException("Account has been deactivated. Please contact support.");
		}
		if (UserStatus.BANNED.name().equalsIgnoreCase(user.getStatus())) {
			throw new IllegalStateException("Account is suspended.");
		}
	}

	/**
	 * Update User Password.
	 * Validates current password and updates with new BCrypt hash.
	 */
	@Transactional
	public ApiResponse updatePassword(UUID userId, UpdatePasswordRequest request) {
		User user = userRepository.findById(userId)
			.orElseThrow(() -> new IllegalArgumentException("User not found with ID: " + userId));

		if (user.getPassword() == null || request.getOldPassword() == null || !passwordEncoder.matches(request.getOldPassword(), user.getPassword())) {
			throw new IllegalArgumentException("Incorrect current password");
		}
		if (request.getNewPassword() == null || request.getNewPassword().length() < 6) {
			throw new IllegalArgumentException("New password must be at least 6 characters long");
		}

		user.setPassword(passwordEncoder.encode(request.getNewPassword()));
		userRepository.save(user);
		log.info("Password updated successfully for user: {}", user.getEmail());

		return ApiResponse.builder()
			.success(true)
			.message("Password updated successfully")
			.build();
	}

	/**
	 * Forgot Password - Generates and sends a 6-digit random code expiring in 1 minute via email.
	 */
	public ApiResponse sendForgotPasswordOtp(ForgotPasswordRequest request) {
		String normalizedEmail = request.getEmail() != null ? request.getEmail().trim().toLowerCase() : "";
		if (!userRepository.existsByEmail(normalizedEmail)) {
			throw new IllegalArgumentException("No registered account found with email: " + normalizedEmail);
		}

		String code = otpService.issue(normalizedEmail);

		// Send email via EmailService asynchronously to provide instantaneous HTTP response
		CompletableFuture.runAsync(() -> {
			try {
				emailService.sendPasswordResetOtp(normalizedEmail, code);
			} catch (Exception e) {
				log.error("Failed to dispatch password reset OTP email to {}: {}", normalizedEmail, e.getMessage());
			}
		});

		return ApiResponse.builder()
			.success(true)
			.message("A 6-digit verification code has been sent to your email. The code expires in 1 minute.")
			.build();
	}

	/**
	 * Verify 6-digit OTP code before 1-minute expiration.
	 */
	public ApiResponse verifyOtp(VerifyOtpRequest request) {
		String normalizedEmail = request.getEmail() != null ? request.getEmail().trim().toLowerCase() : "";
		otpService.verify(normalizedEmail, request.getCode());
		log.info("OTP verified successfully for email: {}", normalizedEmail);

		return ApiResponse.builder()
			.success(true)
			.message("Verification code verified successfully.")
			.build();
	}

	/**
	 * Reset Password using the 6-digit OTP code before it expires in 1 minute.
	 */
	@Transactional
	public ApiResponse resetPassword(ResetPasswordRequest request) {
		String normalizedEmail = request.getEmail() != null ? request.getEmail().trim().toLowerCase() : "";
		if (request.getNewPassword() == null || request.getNewPassword().length() < 6) {
			throw new IllegalArgumentException("New password must be at least 6 characters long.");
		}
		otpService.verify(normalizedEmail, request.getCode());
		// One use only, so an intercepted code cannot be replayed.
		otpService.invalidate(normalizedEmail);

		User user = userRepository.findByEmail(normalizedEmail)
			.orElseThrow(() -> new IllegalArgumentException("User not found with email: " + normalizedEmail));

		user.setPassword(passwordEncoder.encode(request.getNewPassword()));
		userRepository.save(user);

		log.info("Password reset successfully using OTP for user: {}", user.getEmail());

		return ApiResponse.builder()
			.success(true)
			.message("Password has been reset successfully. You can now log in with your new password.")
			.build();
	}

	/**
	 * Retrieve User profile by ID.
	 */
	public UserResponse getUserById(UUID id) {
		User user = userRepository.findById(id)
			.orElseThrow(() -> new IllegalArgumentException("User not found with ID: " + id));
		return UserResponse.fromUser(user);
	}

	/**
	 * What other riders may see of a user.
	 */
	public UserResponse getPublicProfile(UUID id) {
		User user = userRepository.findById(id)
			.orElseThrow(() -> new IllegalArgumentException("User not found with ID: " + id));
		return UserResponse.publicProfile(user);
	}

	/**
	 * Retrieve User profile by Email.
	 */
	public UserResponse getUserByEmail(String email) {
		String normalizedEmail = email != null ? email.trim().toLowerCase() : "";
		User user = userRepository.findByEmail(normalizedEmail)
			.orElseThrow(() -> new IllegalArgumentException("User not found with email: " + normalizedEmail));
		return UserResponse.fromUser(user);
	}

	@Transactional
	public UserResponse updateAvatar(UUID userId, String url) {
		User user = userRepository.findById(userId)
			.orElseThrow(() -> new IllegalArgumentException("User not found with ID: " + userId));
		user.setAvatar(url);
		log.info("Updated avatar of user {}", userId);
		return UserResponse.fromUser(userRepository.save(user));
	}

	/**
	 * Store the rider's latest position, used to find helpers near an SOS.
	 */
	public void updateLocation(UUID userId, Double latitude, Double longitude) {
		if (userId == null) {
			throw new IllegalArgumentException("userId is required");
		}
		if (!GeoUtils.isValid(latitude, longitude)) {
			throw new IllegalArgumentException("A valid latitude and longitude are required");
		}
		userRepository.updateLocation(userId, latitude, longitude);
	}
}
