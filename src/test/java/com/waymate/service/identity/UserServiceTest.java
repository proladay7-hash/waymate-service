package com.waymate.service.identity;

import com.waymate.service.common.ApiResponse;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class UserServiceTest {

	@Mock
	private UserRepository userRepository;

	@Mock
	private PasswordEncoder passwordEncoder;

	@Mock
	private EmailService emailService;

	@Mock
	private JwtService jwtService;

	@Mock
	private OtpService otpService;

	@InjectMocks
	private UserService userService;

	private User sampleUser;
	private UUID sampleUserId;

	@BeforeEach
	void setUp() {
		sampleUserId = UUID.randomUUID();
		sampleUser = User.builder()
			.id(sampleUserId)
			.name("Duc Hoang")
			.email("duc.hoang@waymate.com")
			.password("encoded_pass_123")
			.role(Role.USER.name())
			.status(UserStatus.ACTIVE.name())
			.point(50L)
			.isDeleted(false)
			.createdAt(Instant.now())
			.build();

	}

	@Test
	@DisplayName("Signup success creates new user and returns JWT token")
	void signup_Success() {
		SignupRequest request = SignupRequest.builder()
			.email("duc.hoang@waymate.com")
			.name("Duc Hoang")
			.password("password123")
			.build();

		when(userRepository.existsByEmail("duc.hoang@waymate.com")).thenReturn(false);
		when(passwordEncoder.encode("password123")).thenReturn("encoded_pass_123");
		when(userRepository.saveAndFlush(any(User.class))).thenReturn(sampleUser);
		when(jwtService.generateToken(any(User.class))).thenReturn("mock-jwt-token");

		AuthResponse response = userService.signup(request);

		assertNotNull(response);
		assertTrue(response.isSuccess());
		assertEquals("mock-jwt-token", response.getToken());
		assertEquals("duc.hoang@waymate.com", response.getUser().getEmail());
		verify(userRepository).saveAndFlush(any(User.class));
	}

	@Test
	@DisplayName("Signup throws exception when email already exists")
	void signup_DuplicateEmail_ThrowsException() {
		SignupRequest request = SignupRequest.builder()
			.email("duc.hoang@waymate.com")
			.password("password123")
			.build();

		when(userRepository.existsByEmail("duc.hoang@waymate.com")).thenReturn(true);

		IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> userService.signup(request));
		assertTrue(ex.getMessage().contains("already exists"));
		verify(userRepository, never()).saveAndFlush(any());
	}

	@Test
	@DisplayName("Signup throws exception when email is empty")
	void signup_EmptyEmail_ThrowsException() {
		SignupRequest request = SignupRequest.builder()
			.email("")
			.password("password123")
			.build();

		assertThrows(IllegalArgumentException.class, () -> userService.signup(request));
	}

	@Test
	@DisplayName("SignIn success with valid credentials")
	void signIn_Success() {
		SigninRequest request = SigninRequest.builder()
			.email("duc.hoang@waymate.com")
			.password("password123")
			.build();

		when(userRepository.findByEmail("duc.hoang@waymate.com")).thenReturn(Optional.of(sampleUser));
		when(passwordEncoder.matches("password123", "encoded_pass_123")).thenReturn(true);
		when(userRepository.save(any(User.class))).thenReturn(sampleUser);
		when(jwtService.generateToken(any(User.class))).thenReturn("mock-jwt-token");

		AuthResponse response = userService.signIn(request);

		assertNotNull(response);
		assertTrue(response.isSuccess());
		assertEquals("mock-jwt-token", response.getToken());
	}

	@Test
	@DisplayName("SignIn fails on incorrect password")
	void signIn_WrongPassword_ThrowsException() {
		SigninRequest request = SigninRequest.builder()
			.email("duc.hoang@waymate.com")
			.password("wrong_password")
			.build();

		when(userRepository.findByEmail("duc.hoang@waymate.com")).thenReturn(Optional.of(sampleUser));
		when(passwordEncoder.matches("wrong_password", "encoded_pass_123")).thenReturn(false);

		assertThrows(IllegalArgumentException.class, () -> userService.signIn(request));
	}

	@Test
	@DisplayName("SignIn fails when account is deactivated or banned")
	void signIn_BannedOrDeactivated_ThrowsException() {
		sampleUser.setStatus(UserStatus.BANNED.name());
		SigninRequest request = SigninRequest.builder()
			.email("duc.hoang@waymate.com")
			.password("password123")
			.build();

		when(userRepository.findByEmail("duc.hoang@waymate.com")).thenReturn(Optional.of(sampleUser));

		assertThrows(IllegalStateException.class, () -> userService.signIn(request));
	}

	@Test
	@DisplayName("Update password success when old password is correct")
	void updatePassword_Success() {
		UpdatePasswordRequest request = UpdatePasswordRequest.builder()
			.oldPassword("password123")
			.newPassword("newpassword456")
			.build();

		when(userRepository.findById(sampleUserId)).thenReturn(Optional.of(sampleUser));
		when(passwordEncoder.matches("password123", "encoded_pass_123")).thenReturn(true);
		when(passwordEncoder.encode("newpassword456")).thenReturn("encoded_new_pass");

		ApiResponse response = userService.updatePassword(sampleUserId, request);

		assertTrue(response.isSuccess());
		verify(userRepository).save(sampleUser);
	}

	@Test
	@DisplayName("Update password fails on invalid old password")
	void updatePassword_InvalidOldPassword_ThrowsException() {
		UpdatePasswordRequest request = UpdatePasswordRequest.builder()
			.oldPassword("bad_password")
			.newPassword("newpassword456")
			.build();

		when(userRepository.findById(sampleUserId)).thenReturn(Optional.of(sampleUser));
		when(passwordEncoder.matches("bad_password", "encoded_pass_123")).thenReturn(false);

		assertThrows(IllegalArgumentException.class, () -> userService.updatePassword(sampleUserId, request));
	}

	@Test
	@DisplayName("ForgotPassword sends 6-digit OTP code")
	void sendForgotPasswordOtp_Success() {
		ForgotPasswordRequest request = ForgotPasswordRequest.builder()
			.email("duc.hoang@waymate.com")
			.build();

		when(userRepository.existsByEmail("duc.hoang@waymate.com")).thenReturn(true);

		ApiResponse res = userService.sendForgotPasswordOtp(request);
		assertTrue(res.isSuccess());
	}

	@Test
	@DisplayName("resetPassword checks the code, then makes it unusable")
	void resetPassword_ConsumesCode() {
		when(userRepository.findByEmail("duc.hoang@waymate.com")).thenReturn(Optional.of(sampleUser));

		userService.resetPassword(ResetPasswordRequest.builder()
			.email("duc.hoang@waymate.com").code("123456").newPassword("newpassword456").build());

		InOrder order = inOrder(otpService, userRepository);
		order.verify(otpService).verify("duc.hoang@waymate.com", "123456");
		order.verify(otpService).invalidate("duc.hoang@waymate.com");
		order.verify(userRepository).save(sampleUser);
	}

	@Test
	@DisplayName("resetPassword keeps the old password when the code is wrong")
	void resetPassword_WrongCode() {
		doThrow(new IllegalArgumentException("wrong")).when(otpService).verify(any(), any());

		assertThrows(IllegalArgumentException.class, () -> userService.resetPassword(ResetPasswordRequest.builder()
			.email("duc.hoang@waymate.com").code("000000").newPassword("newpassword456").build()));
		verify(userRepository, never()).save(any());
	}

	@Test
	@DisplayName("GetUserById returns UserResponse when user exists")
	void getUserById_Success() {
		when(userRepository.findById(sampleUserId)).thenReturn(Optional.of(sampleUser));

		UserResponse resp = userService.getUserById(sampleUserId);

		assertNotNull(resp);
		assertEquals("Duc Hoang", resp.getName());
		assertEquals("duc.hoang@waymate.com", resp.getEmail());
	}

	@Test
	@DisplayName("GetUserById throws when user not found")
	void getUserById_NotFound_ThrowsException() {
		UUID randomId = UUID.randomUUID();
		when(userRepository.findById(randomId)).thenReturn(Optional.empty());

		assertThrows(IllegalArgumentException.class, () -> userService.getUserById(randomId));
	}

	@Test
	@DisplayName("Google login does not let a banned account back in")
	void googleLogin_Banned() {
		sampleUser.setStatus(UserStatus.BANNED.name());
		var google = new GoogleIdentityService.GoogleProfile("duc.hoang@waymate.com", "Duc", null);
		when(userRepository.findByEmail("duc.hoang@waymate.com")).thenReturn(Optional.of(sampleUser));

		assertThrows(IllegalStateException.class, () -> userService.googleLogin(google));
	}
}
