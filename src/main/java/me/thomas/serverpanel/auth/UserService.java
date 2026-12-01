package me.thomas.serverpanel.auth;

import me.thomas.serverpanel.web.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;

@Service
public class UserService {

    private final UserRepository users;
    private final SessionRepository sessions;
    private final AuthService authService;

    public UserService(UserRepository users, SessionRepository sessions, AuthService authService) {
        this.users = users;
        this.sessions = sessions;
        this.authService = authService;
    }

    public List<User> list() {
        return users.findAll();
    }

    public User create(String username, String password, Role role) {
        String cleaned = username.trim();
        if (users.findByUsername(cleaned).isPresent()) {
            throw ApiException.conflict("A user named '" + cleaned + "' already exists");
        }
        long id = users.insert(cleaned, authService.encode(password), role, Instant.now());
        return users.findById(id).orElseThrow();
    }

    public User update(long id, Role role, String newPassword, User actingUser) {
        User target = users.findById(id).orElseThrow(() -> ApiException.notFound("User not found"));
        if (role != null && role != target.role()) {
            if (target.role() == Role.ADMIN && users.countAdmins() <= 1) {
                throw ApiException.conflict("The panel must keep at least one administrator");
            }
            users.updateRole(id, role);
            // A downgrade must not leave an old session with the permissions it no longer has.
            if (!role.atLeast(target.role())) {
                sessions.deleteByUser(id);
            }
        }
        if (newPassword != null && !newPassword.isBlank()) {
            if (newPassword.length() < 10) {
                throw ApiException.badRequest("Passwords must be at least 10 characters");
            }
            users.updatePassword(id, authService.encode(newPassword));
            sessions.deleteByUser(id);
        }
        return users.findById(id).orElseThrow();
    }

    public void delete(long id, User actingUser) {
        User target = users.findById(id).orElseThrow(() -> ApiException.notFound("User not found"));
        if (target.id() == actingUser.id()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "You cannot delete your own account");
        }
        if (target.role() == Role.ADMIN && users.countAdmins() <= 1) {
            throw ApiException.conflict("The panel must keep at least one administrator");
        }
        sessions.deleteByUser(id);
        users.delete(id);
    }
}
