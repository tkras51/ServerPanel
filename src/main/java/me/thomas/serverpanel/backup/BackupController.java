package me.thomas.serverpanel.backup;

import me.thomas.serverpanel.auth.RequireRole;
import me.thomas.serverpanel.auth.Role;
import me.thomas.serverpanel.server.ServerService;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/servers/{id}/backups")
public class BackupController {

    private final BackupService backupService;
    private final ServerService serverService;

    public BackupController(BackupService backupService, ServerService serverService) {
        this.backupService = backupService;
        this.serverService = serverService;
    }

    @GetMapping
    public Map<String, List<BackupService.BackupInfo>> list(@PathVariable long id) {
        serverService.get(id);
        return Map.of("backups", backupService.list(id));
    }

    @PostMapping
    @RequireRole(Role.OPERATOR)
    public ResponseEntity<BackupService.BackupInfo> create(@PathVariable long id) {
        BackupService.BackupInfo backup = backupService.create(serverService.get(id));
        return ResponseEntity.status(HttpStatus.CREATED).body(backup);
    }

    @DeleteMapping("/{name}")
    @RequireRole(Role.OPERATOR)
    public ResponseEntity<Void> delete(@PathVariable long id, @PathVariable String name) {
        serverService.get(id);
        backupService.delete(id, name);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{name}/download")
    public ResponseEntity<Resource> download(@PathVariable long id, @PathVariable String name) {
        serverService.get(id);
        Path file = backupService.path(id, name);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(name).build().toString())
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(new FileSystemResource(file));
    }
}
