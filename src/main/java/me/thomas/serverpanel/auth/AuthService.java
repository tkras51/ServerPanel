package me.thomas.serverpanel.auth;

import me.thomas.serverpanel.config.AppProperties;
import me.thomas.serverpanel.web.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;

@Service
public class AuthService {

    /** A real BCrypt hash verified when the username does not exist, so both paths cost the same. */
    private static final String DUMMY_HASH = "$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy";

    private final UserRepository users;
    private final SessionRepository sessions;
    private final PasswordEncoder passwordEncoder;
    private final AppProperties properties;
    private final SecureRandom random = new SecureRandom();

    public AuthService(UserRepository users, SessionRepository sessions, PasswordEncoder passwordEncoder,
                       AppProperties properties) {
        this.users = users;
        this.sessions = sessions;
        this.passwordEncoder = passwordEncoder;
        this.properties = properties;
    }

    public record IssuedSession(String token, User user, Instant expiresAt) {
    }

    public Optional<IssuedSession> login(String username, String password) {
        Optional<User> found = users.findByUsername(username);
        String hash = found.map(User::passwordHash).orElse(DUMMY_HASH);
        boolean matches = passwordEncoder.matches(password, hash);
        if (found.isEmpty() || !matches) {
            return Optional.empty();
        }
        User user = found.get();
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        Instant now = Instant.now();
        Instant expiresAt = now.plus(properties.getSessionTtl());
        sessions.insert(token, user.id(), now, expiresAt);
        sessions.deleteExpired(now);
        return Optional.of(new IssuedSession(token, user, expiresAt));
    }

    public Optional<User> resolve(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        return sessions.findValidUserId(token, Instant.now()).flatMap(users::findById);
    }

    public void logout(String token) {
        if (token != null && !token.isBlank()) {
            sessions.delete(token);
        }
    }

    public void changePassword(User user, String currentPassword, String newPassword) {
        if (!passwordEncoder.matches(currentPassword, user.passwordHash())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Current password is incorrect");
        }
        if (currentPassword.equals(newPassword)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "The new password must differ from the current one");
        }
        users.updatePassword(user.id(), passwordEncoder.encode(newPassword));
        sessions.deleteByUser(user.id());
    }

    public String encode(String rawPassword) {
        return passwordEncoder.encode(rawPassword);
    }
}
