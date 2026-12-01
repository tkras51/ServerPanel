package me.thomas.serverpanel.auth;

import java.time.Instant;

public record User(long id, String username, String passwordHash, Role role, Instant createdAt) {

    public boolean isAdmin() {
        return role == Role.ADMIN;
    }
}
