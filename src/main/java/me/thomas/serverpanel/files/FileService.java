package me.thomas.serverpanel.files;

import me.thomas.serverpanel.config.AppProperties;
import me.thomas.serverpanel.server.ServerInstance;
import me.thomas.serverpanel.server.ServerPaths;
import me.thomas.serverpanel.web.ApiException;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

@Service
public class FileService {

    private static final long MAX_TEXT_BYTES = 2L * 1024 * 1024;

    private final AppProperties properties;

    public FileService(AppProperties properties) {
        this.properties = properties;
    }

    public record FileEntry(String name, String path, boolean directory, long size, Instant modified) {
    }

    public List<FileEntry> list(ServerInstance instance, String path) {
        Path root = root(instance);
        Path directory = PathGuard.resolve(root, path);
        if (!Files.isDirectory(directory)) {
            throw ApiException.notFound("Directory not found: " + path);
        }
        try (Stream<Path> entries = Files.list(directory)) {
            return entries
                    .map(entry -> new FileEntry(
                            entry.getFileName().toString(),
                            PathGuard.relative(root, entry),
                            Files.isDirectory(entry),
                            sizeOf(entry),
                            lastModified(entry)))
                    .sorted(Comparator.comparing(FileEntry::directory).reversed()
                            .thenComparing(FileEntry::name, String.CASE_INSENSITIVE_ORDER))
                    .toList();
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not list " + path, exception);
        }
    }

    public String readText(ServerInstance instance, String path) {
        Path file = PathGuard.resolve(root(instance), path);
        if (!Files.isRegularFile(file)) {
            throw ApiException.notFound("File not found: " + path);
        }
        try {
            long size = Files.size(file);
            if (size > MAX_TEXT_BYTES) {
                throw ApiException.badRequest("Files larger than 2 MB cannot be edited in the browser");
            }
            byte[] bytes = Files.readAllBytes(file);
            if (looksBinary(bytes)) {
                throw ApiException.badRequest("This file is binary; download it instead");
            }
            return new String(bytes, StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not read " + path, exception);
        }
    }

    public void writeText(ServerInstance instance, String path, String content) {
        Path file = PathGuard.resolve(root(instance), path);
        if (Files.isDirectory(file)) {
            throw ApiException.badRequest("Cannot write to a directory");
        }
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_TEXT_BYTES) {
            throw ApiException.badRequest("Files larger than 2 MB cannot be saved from the browser");
        }
        try {
            if (file.getParent() != null) {
                Files.createDirectories(file.getParent());
            }
            Files.write(file, bytes);
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not write " + path, exception);
        }
    }

    public FileEntry createDirectory(ServerInstance instance, String path) {
        Path root = root(instance);
        Path directory = PathGuard.resolve(root, path);
        try {
            Files.createDirectories(directory);
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not create " + path, exception);
        }
        return new FileEntry(directory.getFileName().toString(), PathGuard.relative(root, directory), true,
                sizeOf(directory), lastModified(directory));
    }

    public void delete(ServerInstance instance, String path) {
        Path root = root(instance);
        Path target = PathGuard.resolve(root, path);
        if (target.equals(root)) {
            throw ApiException.badRequest("Refusing to delete the server directory itself");
        }
        try {
            if (Files.isDirectory(target)) {
                try (Stream<Path> walk = Files.walk(target)) {
                    for (Path entry : walk.sorted(Comparator.reverseOrder()).toList()) {
                        Files.deleteIfExists(entry);
                    }
                }
            } else {
                Files.deleteIfExists(target);
            }
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not delete " + path, exception);
        }
    }

    public FileEntry rename(ServerInstance instance, String from, String to) {
        Path root = root(instance);
        Path source = PathGuard.resolve(root, from);
        Path destination = PathGuard.resolve(root, to);
        if (!Files.exists(source)) {
            throw ApiException.notFound("File not found: " + from);
        }
        if (Files.exists(destination)) {
            throw ApiException.conflict("'" + to + "' already exists");
        }
        try {
            if (destination.getParent() != null) {
                Files.createDirectories(destination.getParent());
            }
            Files.move(source, destination);
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not rename " + from, exception);
        }
        return new FileEntry(destination.getFileName().toString(), PathGuard.relative(root, destination),
                Files.isDirectory(destination), sizeOf(destination), lastModified(destination));
    }

    public FileEntry upload(ServerInstance instance, String directory, MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw ApiException.badRequest("No file was uploaded");
        }
        String name = StringUtils.getFilename(file.getOriginalFilename());
        if (name == null || name.isBlank() || name.equals(".") || name.equals("..")) {
            throw ApiException.badRequest("The uploaded file has no usable name");
        }
        Path root = root(instance);
        Path target = PathGuard.resolve(root, directory == null ? name : directory + "/" + name);
        try {
            if (target.getParent() != null) {
                Files.createDirectories(target.getParent());
            }
            try (var input = file.getInputStream()) {
                Files.copy(input, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not store the upload", exception);
        }
        return new FileEntry(target.getFileName().toString(), PathGuard.relative(root, target), false,
                sizeOf(target), lastModified(target));
    }

    public Resource download(ServerInstance instance, String path) {
        Path file = PathGuard.resolve(root(instance), path);
        if (!Files.isRegularFile(file)) {
            throw ApiException.notFound("File not found: " + path);
        }
        return new FileSystemResource(file);
    }

    public Path root(ServerInstance instance) {
        Path directory = ServerPaths.of(properties, instance);
        try {
            Files.createDirectories(directory);
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not create the server directory", exception);
        }
        return directory;
    }

    private long sizeOf(Path path) {
        try {
            return Files.isDirectory(path) ? 0 : Files.size(path);
        } catch (IOException exception) {
            return 0;
        }
    }

    private Instant lastModified(Path path) {
        try {
            FileTime time = Files.getLastModifiedTime(path);
            return time.toInstant();
        } catch (IOException exception) {
            return Instant.EPOCH;
        }
    }

    private boolean looksBinary(byte[] bytes) {
        int limit = Math.min(bytes.length, 8000);
        for (int index = 0; index < limit; index++) {
            if (bytes[index] == 0) {
                return true;
            }
        }
        return false;
    }
}
