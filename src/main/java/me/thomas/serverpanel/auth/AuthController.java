package me.thomas.serverpanel.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import me.thomas.serverpanel.config.AppProperties;
import me.thomas.serverpanel.web.ApiException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;
    private final LoginThrottle throttle;
    private final AppProperties properties;

    public AuthController(AuthService authService, LoginThrottle throttle, AppProperties properties) {
        this.authService = authService;
        this.throttle = throttle;
        this.properties = properties;
    }

    public record LoginRequest(@NotBlank @Size(max = 64) String username,
                               @NotBlank @Size(max = 128) String password) {
    }

    public record PasswordChangeRequest(@NotBlank String currentPassword,
                                        @NotBlank @Size(min = 10, max = 128) String newPassword) {
    }

    public record UserView(long id, String username, Role role, Instant createdAt) {

        public static UserView of(User user) {
            return new UserView(user.id(), user.username(), user.role(), user.createdAt());
        }
    }

    @PostMapping("/login")
    public ResponseEntity<Map<String, UserView>> login(@Valid @RequestBody LoginRequest request,
                                                       HttpServletRequest servletRequest,
                                                       HttpServletResponse servletResponse) {
        String client = servletRequest.getRemoteAddr();
        throttle.check(client);
        var session = authService.login(request.username(), request.password());
        if (session.isEmpty()) {
            throttle.recordFailure(client);
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Invalid username or password");
        }
        throttle.clear(client);
        servletResponse.addHeader(HttpHeaders.SET_COOKIE, cookie(session.get().token(),
                properties.getSessionTtl()).toString());
        return ResponseEntity.ok(Map.of("user", UserView.of(session.get().user())));
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(HttpServletRequest request, HttpServletResponse response) {
        authService.logout(Tokens.from(request));
        response.addHeader(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO).toString());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/me")
    public Map<String, UserView> me(HttpServletRequest request) {
        return Map.of("user", UserView.of(AuthAttributes.require(request)));
    }

    @PostMapping("/password")
    public ResponseEntity<Void> changePassword(@Valid @RequestBody PasswordChangeRequest request,
                                               HttpServletRequest servletRequest,
                                               HttpServletResponse servletResponse) {
        User user = AuthAttributes.require(servletRequest);
        authService.changePassword(user, request.currentPassword(), request.newPassword());
        servletResponse.addHeader(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO).toString());
        return ResponseEntity.noContent().build();
    }

    private ResponseCookie cookie(String value, Duration maxAge) {
        return ResponseCookie.from(Tokens.COOKIE_NAME, value)
                .httpOnly(true)
                .secure(properties.isSecureCookies())
                .sameSite("Lax")
                .path("/")
                .maxAge(maxAge)
                .build();
    }
}
