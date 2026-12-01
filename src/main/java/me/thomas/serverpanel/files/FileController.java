package me.thomas.serverpanel.files;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import me.thomas.serverpanel.auth.RequireRole;
import me.thomas.serverpanel.auth.Role;
import me.thomas.serverpanel.server.ServerInstance;
import me.thomas.serverpanel.server.ServerService;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/servers/{id}/files")
public class FileController {

    private final FileService fileService;
    private final ServerService serverService;

    public FileController(FileService fileService, ServerService serverService) {
        this.fileService = fileService;
        this.serverService = serverService;
    }

    public record ListResponse(String path, List<FileService.FileEntry> entries) {
    }

    public record ContentResponse(String path, String content) {
    }

    public record WriteRequest(@NotBlank String path, @NotNull String content) {
    }

    public record PathRequest(@NotBlank String path) {
    }

    public record RenameRequest(@NotBlank String from, @NotBlank String to) {
    }

    @GetMapping
    public ListResponse list(@org.springframework.web.bind.annotation.PathVariable long id,
                             @RequestParam(defaultValue = "") String path) {
        ServerInstance instance = serverService.get(id);
        return new ListResponse(path, fileService.list(instance, path));
    }

    @GetMapping("/content")
    public ContentResponse content(@org.springframework.web.bind.annotation.PathVariable long id,
                                   @RequestParam String path) {
        ServerInstance instance = serverService.get(id);
        return new ContentResponse(path, fileService.readText(instance, path));
    }

    @PutMapping("/content")
    @RequireRole(Role.OPERATOR)
    public ResponseEntity<Void> write(@org.springframework.web.bind.annotation.PathVariable long id,
                                      @Valid @RequestBody WriteRequest request) {
        fileService.writeText(serverService.get(id), request.path(), request.content());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/mkdir")
    @RequireRole(Role.OPERATOR)
    public FileService.FileEntry mkdir(@org.springframework.web.bind.annotation.PathVariable long id,
                                       @Valid @RequestBody PathRequest request) {
        return fileService.createDirectory(serverService.get(id), request.path());
    }

    @PostMapping("/rename")
    @RequireRole(Role.OPERATOR)
    public FileService.FileEntry rename(@org.springframework.web.bind.annotation.PathVariable long id,
                                        @Valid @RequestBody RenameRequest request) {
        return fileService.rename(serverService.get(id), request.from(), request.to());
    }

    @PostMapping("/upload")
    @RequireRole(Role.OPERATOR)
    public FileService.FileEntry upload(@org.springframework.web.bind.annotation.PathVariable long id,
                                        @RequestParam(defaultValue = "") String path,
                                        @RequestParam("file") MultipartFile file) {
        return fileService.upload(serverService.get(id), path, file);
    }

    @DeleteMapping
    @RequireRole(Role.OPERATOR)
    public ResponseEntity<Void> delete(@org.springframework.web.bind.annotation.PathVariable long id,
                                       @RequestParam String path) {
        fileService.delete(serverService.get(id), path);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/download")
    public ResponseEntity<Resource> download(@org.springframework.web.bind.annotation.PathVariable long id,
                                             @RequestParam String path) {
        ServerInstance instance = serverService.get(id);
        Resource resource = fileService.download(instance, path);
        String filename = java.nio.file.Path.of(path).getFileName().toString();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(filename).build().toString())
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(resource);
    }

    @GetMapping("/plugins")
    public Map<String, List<FileService.FileEntry>> plugins(
            @org.springframework.web.bind.annotation.PathVariable long id) {
        ServerInstance instance = serverService.get(id);
        List<FileService.FileEntry> jars = fileService.list(instance, "plugins").stream()
                .filter(entry -> !entry.directory() && entry.name().toLowerCase().endsWith(".jar"))
                .toList();
        return Map.of("plugins", jars);
    }
}
