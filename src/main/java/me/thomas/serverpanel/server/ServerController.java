package me.thomas.serverpanel.server;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import me.thomas.serverpanel.auth.RequireRole;
import me.thomas.serverpanel.auth.Role;
import me.thomas.serverpanel.process.ProcessManager;
import me.thomas.serverpanel.process.RuntimeInfo;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/servers")
public class ServerController {

    private final ServerService serverService;
    private final ProcessManager processManager;

    public ServerController(ServerService serverService, ProcessManager processManager) {
        this.serverService = serverService;
        this.processManager = processManager;
    }

    public record ServerView(long id, String name, String type, String directory, String jarFile,
                             String javaArgs, int memoryMb, int port, boolean autoStart, Instant createdAt,
                             RuntimeInfo runtime) {

        static ServerView of(ServerInstance instance, RuntimeInfo runtime) {
            return new ServerView(instance.id(), instance.name(), instance.type().name(), instance.directory(),
                    instance.jarFile(), instance.javaArgs(), instance.memoryMb(), instance.port(),
                    instance.autoStart(), instance.createdAt(), runtime);
        }
    }

    public record CreateServerRequest(
            @NotBlank @Pattern(regexp = "[A-Za-z0-9][A-Za-z0-9_-]{2,31}",
                    message = "Use 3-32 letters, digits, dashes or underscores") String name,
            @NotNull ServerType type,
            @NotNull @Min(512) @Max(65536) Integer memoryMb,
            @NotNull @Min(1024) @Max(65535) Integer port,
            @Pattern(regexp = "[A-Za-z0-9._-]{1,64}", message = "Use a plain jar file name") String jarFile,
            @Size(max = 512) String javaArgs,
            boolean autoStart) {
    }

    public record UpdateServerRequest(@Min(512) @Max(65536) Integer memoryMb,
                                      @Min(1024) @Max(65535) Integer port,
                                      @Pattern(regexp = "[A-Za-z0-9._-]{1,64}",
                                              message = "Use a plain jar file name") String jarFile,
                                      @Size(max = 512) String javaArgs,
                                      Boolean autoStart) {
    }

    public record CommandRequest(@NotBlank @Size(max = 1000) String command) {
    }

    @GetMapping
    public Map<String, List<ServerView>> list() {
        List<ServerView> servers = serverService.list().stream()
                .map(instance -> ServerView.of(instance, processManager.info(instance.id())))
                .toList();
        return Map.of("servers", servers);
    }

    @GetMapping("/{id}")
    public ServerView get(@PathVariable long id) {
        ServerInstance instance = serverService.get(id);
        return ServerView.of(instance, processManager.info(id));
    }

    @PostMapping
    @RequireRole(Role.OPERATOR)
    public ResponseEntity<ServerView> create(@Valid @RequestBody CreateServerRequest request) {
        ServerInstance created = serverService.create(request.name(), request.type(), request.memoryMb(),
                request.port(), request.jarFile(), request.javaArgs(), request.autoStart());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ServerView.of(created, processManager.info(created.id())));
    }

    @PatchMapping("/{id}")
    @RequireRole(Role.OPERATOR)
    public ServerView update(@PathVariable long id, @Valid @RequestBody UpdateServerRequest request) {
        ServerInstance updated = serverService.update(id, request.memoryMb(), request.port(),
                request.jarFile(), request.javaArgs(), request.autoStart());
        return ServerView.of(updated, processManager.info(id));
    }

    @DeleteMapping("/{id}")
    @RequireRole(Role.ADMIN)
    public ResponseEntity<Void> delete(@PathVariable long id,
                                       @RequestParam(defaultValue = "false") boolean deleteFiles) {
        serverService.delete(id, deleteFiles);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/start")
    @RequireRole(Role.OPERATOR)
    public Map<String, Object> start(@PathVariable long id) {
        processManager.start(serverService.get(id));
        return Map.of("runtime", processManager.info(id));
    }

    @PostMapping("/{id}/stop")
    @RequireRole(Role.OPERATOR)
    public Map<String, Object> stop(@PathVariable long id) {
        processManager.stop(serverService.get(id));
        return Map.of("runtime", processManager.info(id));
    }

    @PostMapping("/{id}/restart")
    @RequireRole(Role.OPERATOR)
    public Map<String, Object> restart(@PathVariable long id) {
        processManager.restart(serverService.get(id));
        return Map.of("runtime", processManager.info(id));
    }

    @PostMapping("/{id}/kill")
    @RequireRole(Role.OPERATOR)
    public Map<String, Object> kill(@PathVariable long id) {
        processManager.kill(serverService.get(id));
        return Map.of("runtime", processManager.info(id));
    }

    @GetMapping("/{id}/console")
    public Map<String, List<String>> console(@PathVariable long id,
                                             @RequestParam(defaultValue = "200") int lines) {
        serverService.get(id);
        return Map.of("lines", processManager.history(id, Math.max(1, Math.min(lines, 1000))));
    }

    @PostMapping("/{id}/command")
    @RequireRole(Role.OPERATOR)
    public ResponseEntity<Void> command(@PathVariable long id, @Valid @RequestBody CommandRequest request) {
        serverService.get(id);
        processManager.sendCommand(id, request.command());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{id}/stats")
    public RuntimeInfo stats(@PathVariable long id) {
        serverService.get(id);
        return processManager.info(id);
    }
}
