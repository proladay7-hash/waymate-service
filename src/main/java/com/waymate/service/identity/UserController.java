package com.waymate.service.identity;

import com.waymate.service.common.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller for User operations, Authentication, and Account Management.
 */
@RestController
@RequestMapping("/api/v1/user")
@RequiredArgsConstructor
@Tag(name = "User & Authentication", description = "Endpoints for Signup, SignIn, Google OAuth, Password update & recovery")
public class UserController {

	private final UserService userService;
	private final CurrentUserService currentUserService;

	/**
	 * Traditional Signup - creates a new user.
	 */
	@PostMapping("/signup")
	@Operation(summary = "Traditional Signup", description = "Registers a new user and persists their account.")
	public ResponseEntity<AuthResponse> signup(@RequestBody SignupRequest request) {
		AuthResponse response = userService.signup(request);
		return ResponseEntity.status(HttpStatus.CREATED).body(response);
	}

	/**
	 * Traditional Signin - validates email and Bcrypt password.
	 */
	@PostMapping("/signin")
	@Operation(summary = "Traditional SignIn", description = "Authenticates email and password.")
	public ResponseEntity<AuthResponse> signIn(@RequestBody SigninRequest request) {
		AuthResponse response = userService.signIn(request);
		return ResponseEntity.ok(response);
	}

	/**
	 * Update User Password.
	 */
	@PostMapping("/update-password")
	@Operation(summary = "Update Password", description = "Updates password after verifying the old password.")
	public ResponseEntity<ApiResponse> updatePassword(@RequestBody UpdatePasswordRequest request) {
		ApiResponse response = userService.updatePassword(currentUserService.requireUserId(), request);
		return ResponseEntity.ok(response);
	}

	/**
	 * Forgot Password - sends a 6-digit verification code expiring in 1 minute via email.
	 */
	@PostMapping("/forgot-password")
	@Operation(summary = "Forgot Password (Send OTP)", description = "Generates and sends a 6-digit OTP code expiring in 1 minute to the user's email.")
	public ResponseEntity<ApiResponse> forgotPassword(@RequestBody ForgotPasswordRequest request) {
		ApiResponse response = userService.sendForgotPasswordOtp(request);
		return ResponseEntity.ok(response);
	}

	/**
	 * Verify OTP - validates the 6-digit verification code against the 1-minute expiration cache.
	 */
	@PostMapping("/verify-otp")
	@Operation(summary = "Verify OTP code", description = "Validates the 6-digit verification code before 1-minute expiration.")
	public ResponseEntity<ApiResponse> verifyOtp(@RequestBody VerifyOtpRequest request) {
		ApiResponse response = userService.verifyOtp(request);
		return ResponseEntity.ok(response);
	}

	/**
	 * Reset Password - verifies 6-digit OTP code (within 1 min) and resets password.
	 */
	@PostMapping("/reset-password")
	@Operation(summary = "Reset Password with OTP", description = "Verifies the 6-digit OTP before 1-minute expiration and updates password.")
	public ResponseEntity<ApiResponse> resetPassword(@RequestBody ResetPasswordRequest request) {
		ApiResponse response = userService.resetPassword(request);
		return ResponseEntity.ok(response);
	}

	/**
	 * Get the profile that belongs to the caller's session token.
	 */
	@GetMapping("/me")
	@Operation(summary = "Get current user", description = "Returns the signed-in user. Requires a Bearer token.")
	public ResponseEntity<UserResponse> getCurrentUser(
		@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization
	) {
		return ResponseEntity.ok(userService.getUserById(currentUserService.requireUserId(authorization)));
	}

	/**
	 * Get User profile by ID.
	 */
	@GetMapping("/{id}")
	@Operation(summary = "Get User by ID", description = "Returns the complete account for the caller's own id and the public profile for any other rider.")
	public ResponseEntity<UserResponse> getUserById(@PathVariable UUID id) {
		UserResponse response = id.equals(currentUserService.requireUserId())
			? userService.getUserById(id)
			: userService.getPublicProfile(id);
		return ResponseEntity.ok(response);
	}

	/**
	 * Get User profile by Email.
	 */
	@GetMapping("/email/{email}")
	@Operation(summary = "Get User by Email", description = "Returns the caller's own account by email address.")
	public ResponseEntity<UserResponse> getUserByEmail(@PathVariable String email) {
		UserResponse response = userService.getUserByEmail(email);
		currentUserService.requireSelf(response.getId());
		return ResponseEntity.ok(response);
	}

	@lombok.Data @lombok.NoArgsConstructor @lombok.AllArgsConstructor @lombok.Builder
	public static class UpdateLocationRequest {
		private Double latitude;
		private Double longitude;
	}

	/**
	 * Update user GPS location.
	 */
	@PostMapping("/location")
	@Operation(summary = "Update location", description = "Updates the signed-in user's GPS position, used to find helpers near an SOS. Requires a Bearer token.")
	public ResponseEntity<ApiResponse> updateLocation(
		@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
		@RequestBody UpdateLocationRequest request
	) {
		userService.updateLocation(currentUserService.requireUserId(authorization), request.getLatitude(), request.getLongitude());
		return ResponseEntity.ok(ApiResponse.builder().success(true).message("Location updated").build());
	}

	@ExceptionHandler(IllegalArgumentException.class)
	public ResponseEntity<ApiResponse> handleIllegalArgument(IllegalArgumentException ex) {
		return ResponseEntity.badRequest().body(
			ApiResponse.builder().success(false).message(ex.getMessage()).build()
		);
	}

	@ExceptionHandler(IllegalStateException.class)
	public ResponseEntity<ApiResponse> handleIllegalState(IllegalStateException ex) {
		return ResponseEntity.status(HttpStatus.FORBIDDEN).body(
			ApiResponse.builder().success(false).message(ex.getMessage()).build()
		);
	}
}