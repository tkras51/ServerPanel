package me.thomas.serverpanel.auth;

import jakarta.servlet.http.HttpServletRequest;
import me.thomas.serverpanel.web.ApiException;
import org.springframework.http.HttpStatus;

public final class AuthAttributes {

    public static final String USER = "serverpanel.user";

    private AuthAttributes() {
    }

    public static User require(HttpServletRequest request) {
        if (request.getAttribute(USER) instanceof User user) {
            return user;
        }
        throw new ApiException(HttpStatus.UNAUTHORIZED, "Authentication required");
    }
}
