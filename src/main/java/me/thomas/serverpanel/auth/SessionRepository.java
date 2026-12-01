package me.thomas.serverpanel.auth;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Optional;

@Repository
public class SessionRepository {

    private final JdbcTemplate jdbc;

    public SessionRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(String token, long userId, Instant createdAt, Instant expiresAt) {
        jdbc.update("INSERT INTO sessions (token, user_id, created_at, expires_at) VALUES (?, ?, ?, ?)",
                token, userId, createdAt.toString(), expiresAt.toString());
    }

    public Optional<Long> findValidUserId(String token, Instant now) {
        return jdbc.query("SELECT user_id FROM sessions WHERE token = ? AND expires_at > ?",
                (rs, row) -> rs.getLong("user_id"), token, now.toString()).stream().findFirst();
    }

    public void delete(String token) {
        jdbc.update("DELETE FROM sessions WHERE token = ?", token);
    }

    public void deleteByUser(long userId) {
        jdbc.update("DELETE FROM sessions WHERE user_id = ?", userId);
    }

    public int deleteExpired(Instant now) {
        return jdbc.update("DELETE FROM sessions WHERE expires_at <= ?", now.toString());
    }
}
