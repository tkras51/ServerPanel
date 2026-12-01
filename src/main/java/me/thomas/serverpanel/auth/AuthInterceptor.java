package me.thomas.serverpanel.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;
import java.util.Map;
import java.util.Optional;

@Component
public class AuthInterceptor implements HandlerInterceptor {

    private final AuthService authService;
    private final ObjectMapper objectMapper;

    public AuthInterceptor(AuthService authService, ObjectMapper objectMapper) {
        this.authService = authService;
        this.objectMapper = objectMapper;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws IOException {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }

        Optional<User> authenticated = authService.resolve(Tokens.from(request));
        if (authenticated.isEmpty()) {
            reject(response, HttpStatus.UNAUTHORIZED, "Authentication required");
            return false;
        }

        User user = authenticated.get();
        request.setAttribute(AuthAttributes.USER, user);

        if (handler instanceof HandlerMethod handlerMethod) {
            RequireRole requirement = handlerMethod.getMethodAnnotation(RequireRole.class);
            if (requirement == null) {
                requirement = handlerMethod.getBeanType().getAnnotation(RequireRole.class);
            }
            if (requirement != null && !user.role().atLeast(requirement.value())) {
                reject(response, HttpStatus.FORBIDDEN,
                        "This action requires the " + requirement.value().name() + " role");
                return false;
            }
        }
        return true;
    }

    private void reject(HttpServletResponse response, HttpStatus status, String message) throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(response.getOutputStream(), Map.of(
                "status", status.value(),
                "error", status.getReasonPhrase(),
                "message", message));
    }
}
