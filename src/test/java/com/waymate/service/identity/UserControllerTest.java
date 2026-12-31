package com.waymate.service.identity;

import com.waymate.service.common.ApiResponse;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class UserControllerTest {

	@Mock
	private UserService userService;

	@Mock
	private UserRepository userRepository;

	@Spy
	private CurrentUserService currentUser = new CurrentUserService(null);

	@InjectMocks
	private UserController userController;

	private UUID userId;
	private AuthResponse sampleAuthResponse;

	@BeforeEach
	void setUp() {
		userId = UUID.randomUUID();
		TestLogin.as(userId);
		sampleAuthResponse = AuthResponse.builder()
			.success(true)
			.message("Success")
			.token("jwt-sample-token")
			.user(UserResponse.builder().id(userId).email("rider@waymate.com").name("Duc Hoang").build())
			.build();
	}

	@Test
	@DisplayName("signup returns 201 CREATED with AuthResponse")
	void signup_ReturnsCreated() {
		SignupRequest request = SignupRequest.builder().email("rider@waymate.com").password("pass123").build();
		when(userService.signup(request)).thenReturn(sampleAuthResponse);

		ResponseEntity<AuthResponse> response = userController.signup(request);

		assertNotNull(response);
		assertEquals(HttpStatus.CREATED, response.getStatusCode());
		assertTrue(response.getBody().isSuccess());
		assertEquals("jwt-sample-token", response.getBody().getToken());
	}

	@Test
	@DisplayName("signIn returns 200 OK with AuthResponse")
	void signIn_ReturnsOk() {
		SigninRequest request = SigninRequest.builder().email("rider@waymate.com").password("pass123").build();
		when(userService.signIn(request)).thenReturn(sampleAuthResponse);

		ResponseEntity<AuthResponse> response = userController.signIn(request);

		assertNotNull(response);
		assertEquals(HttpStatus.OK, response.getStatusCode());
		assertEquals("jwt-sample-token", response.getBody().getToken());
	}

	@Test
	@DisplayName("updatePassword returns 200 OK with ApiResponse")
	void updatePassword_ReturnsOk() {
		UpdatePasswordRequest request = UpdatePasswordRequest.builder().email("rider@waymate.com").build();
		ApiResponse apiResp = ApiResponse.builder().success(true).message("Password updated").build();
		when(userService.updatePassword(userId, request)).thenReturn(apiResp);

		ResponseEntity<ApiResponse> response = userController.updatePassword(request);

		assertNotNull(response);
		assertEquals(HttpStatus.OK, response.getStatusCode());
		assertTrue(response.getBody().isSuccess());
	}

	@Test
	@DisplayName("forgotPassword returns 200 OK with dispatch confirmation")
	void forgotPassword_ReturnsOk() {
		ForgotPasswordRequest request = ForgotPasswordRequest.builder().email("rider@waymate.com").build();
		ApiResponse apiResp = ApiResponse.builder().success(true).message("OTP sent").build();
		when(userService.sendForgotPasswordOtp(request)).thenReturn(apiResp);

		ResponseEntity<ApiResponse> response = userController.forgotPassword(request);

		assertNotNull(response);
		assertEquals(HttpStatus.OK, response.getStatusCode());
		assertTrue(response.getBody().isSuccess());
	}

	@Test
	@DisplayName("verifyOtp returns 200 OK when code matches")
	void verifyOtp_ReturnsOk() {
		VerifyOtpRequest request = VerifyOtpRequest.builder().email("rider@waymate.com").code("123456").build();
		ApiResponse apiResp = ApiResponse.builder().success(true).message("OTP verified").build();
		when(userService.verifyOtp(request)).thenReturn(apiResp);

		ResponseEntity<ApiResponse> response = userController.verifyOtp(request);

		assertNotNull(response);
		assertEquals(HttpStatus.OK, response.getStatusCode());
		assertTrue(response.getBody().isSuccess());
	}

	@Test
	@DisplayName("resetPassword returns 200 OK when reset is successful")
	void resetPassword_ReturnsOk() {
		ResetPasswordRequest request = ResetPasswordRequest.builder().email("rider@waymate.com").code("123456").newPassword("newPass").build();
		ApiResponse apiResp = ApiResponse.builder().success(true).message("Password reset successful").build();
		when(userService.resetPassword(request)).thenReturn(apiResp);

		ResponseEntity<ApiResponse> response = userController.resetPassword(request);

		assertNotNull(response);
		assertEquals(HttpStatus.OK, response.getStatusCode());
		assertTrue(response.getBody().isSuccess());
	}

	@Test
	@DisplayName("own profile is complete, other profiles are public views")
	void getUserById_DependsOnCaller() {
		UUID other = UUID.randomUUID();
		when(userService.getPublicProfile(other)).thenReturn(UserResponse.builder().id(other).build());

		userController.getUserById(userId);
		userController.getUserById(other);

		verify(userService).getUserById(userId);
		verify(userService, never()).getUserById(other);
	}
}
