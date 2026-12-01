package me.thomas.serverpanel.auth;

import me.thomas.serverpanel.web.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Bounded in-memory throttle: at most {@value #MAX_ATTEMPTS} failed logins per client address
 * inside {@link #WINDOW}. Successful logins clear the window.
 */
@Component
public class LoginThrottle {

    private static final int MAX_ATTEMPTS = 10;
    private static final Duration WINDOW = Duration.ofMinutes(5);

    private final Map<String, Deque<Instant>> failures = new ConcurrentHashMap<>();

    public void check(String clientKey) {
        Deque<Instant> attempts = failures.get(clientKey);
        if (attempts == null) {
            return;
        }
        synchronized (attempts) {
            prune(attempts);
            if (attempts.size() >= MAX_ATTEMPTS) {
                throw new ApiException(HttpStatus.TOO_MANY_REQUESTS,
                        "Too many failed login attempts. Try again in a few minutes.");
            }
        }
    }

    public void recordFailure(String clientKey) {
        Deque<Instant> attempts = failures.computeIfAbsent(clientKey, key -> new ArrayDeque<>());
        synchronized (attempts) {
            prune(attempts);
            attempts.addLast(Instant.now());
        }
        if (failures.size() > 10_000) {
            failures.entrySet().removeIf(entry -> {
                synchronized (entry.getValue()) {
                    prune(entry.getValue());
                    return entry.getValue().isEmpty();
                }
            });
        }
    }

    public void clear(String clientKey) {
        failures.remove(clientKey);
    }

    private void prune(Deque<Instant> attempts) {
        Instant cutoff = Instant.now().minus(WINDOW);
        while (!attempts.isEmpty() && attempts.peekFirst().isBefore(cutoff)) {
            attempts.removeFirst();
        }
    }
}
