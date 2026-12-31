package com.waymate.service.identity;

import com.waymate.service.common.RedisRateLimiterService;
import com.waymate.service.identity.GoogleSignInService.Returned;
import com.waymate.service.identity.GoogleSignInService.Started;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.async.DeferredResult;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import org.springframework.web.util.HtmlUtils;

@RestController
@RequestMapping("/api/v1/user/google")
@RequiredArgsConstructor
@Tag(name = "Google sign-in", description = "Sign-in with a Google account, run by the server")
public class GoogleSignInController {

	private static final int STARTS_PER_MINUTE = 20;
	private static final Duration LONGEST_WAIT = Duration.ofSeconds(20);
	private static final Duration PAUSE = Duration.ofMillis(500);

	private final GoogleSignInService signIn;
	private final RedisRateLimiterService rateLimiter;

	public record StartRequest(String challenge, String returnUrl) {
	}

	/** @param waitForAnswer keeps the request open while the rider is choosing. Phones stop the clocks of an app behind the browser, so it cannot ask again by itself. */
	public record FinishRequest(String loginId, String verifier, String code, Boolean waitForAnswer) {
	}

	@PostMapping("/start")
	@Operation(summary = "Start Google sign-in", description = "Returns the address to open in the browser.")
	public ResponseEntity<Started> start(@RequestBody StartRequest request, HttpServletRequest http) {
		rateLimiter.checkLimit("google_sign_in", http.getRemoteAddr(), STARTS_PER_MINUTE, 60);
		String serverUrl = ServletUriComponentsBuilder.fromContextPath(http).build().toUriString();
		return ResponseEntity.ok(signIn.start(request.challenge(), request.returnUrl(), serverUrl));
	}

	@GetMapping("/callback")
	@Operation(summary = "Return from Google", description = "Opened by the browser after the rider chose an account.")
	public ResponseEntity<String> callback(
		@RequestParam(defaultValue = "") String state,
		@RequestParam(required = false) String code,
		@RequestParam(required = false) String error
	) {
		Returned returned = signIn.callback(state, code, error);
		if (returned.redirect() && returned.appUrl() != null) {
			return ResponseEntity.status(HttpStatus.FOUND).location(URI.create(returned.appUrl())).build();
		}
		return ResponseEntity.ok()
			.contentType(new MediaType(MediaType.TEXT_HTML, java.nio.charset.StandardCharsets.UTF_8))
			.cacheControl(CacheControl.noStore())
			.header("Referrer-Policy", "no-referrer")
			.body(page(returned));
	}

	@PostMapping("/finish")
	@Operation(summary = "Finish Google sign-in", description = "Returns the session, or 202 while the rider is still choosing an account.")
	public DeferredResult<ResponseEntity<AuthResponse>> finish(@RequestBody FinishRequest request) {
		DeferredResult<ResponseEntity<AuthResponse>> answer = new DeferredResult<>(LONGEST_WAIT.plusSeconds(10).toMillis());
		if (!Boolean.TRUE.equals(request.waitForAnswer())) {
			answer.setResult(answer(signIn.finish(request.loginId(), request.verifier(), request.code())));
			return answer;
		}
		// A virtual thread costs almost nothing while it sleeps.
		Thread.startVirtualThread(() -> {
			try {
				answer.setResult(answer(waitForResult(request, Instant.now().plus(LONGEST_WAIT))));
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				answer.setResult(answer(Optional.empty()));
			} catch (RuntimeException e) {
				answer.setErrorResult(e);
			}
		});
		return answer;
	}

	private Optional<AuthResponse> waitForResult(FinishRequest request, Instant until) throws InterruptedException {
		while (true) {
			Optional<AuthResponse> session = signIn.finish(request.loginId(), request.verifier(), request.code());
			if (session.isPresent() || !Instant.now().isBefore(until)) {
				return session;
			}
			Thread.sleep(PAUSE);
		}
	}

	private static ResponseEntity<AuthResponse> answer(Optional<AuthResponse> session) {
		return session.map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.accepted().build());
	}

	/** Chrome often refuses to open an app without a tap, so the page also has a button. */
	private static String page(Returned returned) {
		boolean ok = returned.error() == null;
		String button = returned.appUrl() == null ? "" : """
			<a class="button" href="%s">Quay lại WayMate</a>
			<script>location.replace(document.querySelector('a').href)</script>
			""".formatted(HtmlUtils.htmlEscape(returned.appUrl()));
		return """
			<!DOCTYPE html>
			<html lang="vi"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
			<title>WayMate</title><style>
			body{margin:0;min-height:100vh;display:flex;align-items:center;justify-content:center;background:#0b0f19;color:#f8fafc;font:16px/1.5 system-ui,sans-serif}
			main{max-width:340px;padding:24px;text-align:center}
			h1{font-size:22px;margin:0 0 8px}
			.button{display:block;margin-top:24px;padding:14px;border-radius:12px;background:#00a3ff;color:#001529;font-weight:700;text-decoration:none}
			</style></head><body><main><h1>%s</h1><p>%s</p>%s</main></body></html>
			""".formatted(
			ok ? "Đăng nhập thành công" : "Chưa đăng nhập được",
			ok ? "Nếu ứng dụng chưa tự mở, bấm nút bên dưới." : HtmlUtils.htmlEscape(returned.error()),
			button);
	}
}
