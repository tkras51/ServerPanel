package me.thomas.serverpanel.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/users")
@RequireRole(Role.ADMIN)
public class UserController {

    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    public record CreateUserRequest(@NotBlank @Pattern(regexp = "[A-Za-z0-9_.-]{3,32}",
            message = "Use 3-32 letters, digits, dots, dashes or underscores") String username,
                                    @NotBlank @Size(min = 10, max = 128) String password,
                                    @NotNull Role role) {
    }

    public record UpdateUserRequest(Role role, @Size(min = 10, max = 128) String password) {
    }

    @GetMapping
    public Map<String, List<AuthController.UserView>> list() {
        return Map.of("users", userService.list().stream().map(AuthController.UserView::of).toList());
    }

    @PostMapping
    public ResponseEntity<Map<String, AuthController.UserView>> create(@Valid @RequestBody CreateUserRequest request) {
        User created = userService.create(request.username(), request.password(), request.role());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(Map.of("user", AuthController.UserView.of(created)));
    }

    @PatchMapping("/{id}")
    public Map<String, AuthController.UserView> update(@PathVariable long id,
                                                       @Valid @RequestBody UpdateUserRequest request,
                                                       HttpServletRequest servletRequest) {
        User updated = userService.update(id, request.role(), request.password(),
                AuthAttributes.require(servletRequest));
        return Map.of("user", AuthController.UserView.of(updated));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable long id, HttpServletRequest request) {
        userService.delete(id, AuthAttributes.require(request));
        return ResponseEntity.noContent().build();
    }
}
