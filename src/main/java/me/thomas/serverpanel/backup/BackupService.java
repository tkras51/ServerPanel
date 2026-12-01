package me.thomas.serverpanel.backup;

import me.thomas.serverpanel.config.AppProperties;
import me.thomas.serverpanel.server.ServerInstance;
import me.thomas.serverpanel.server.ServerPaths;
import me.thomas.serverpanel.web.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

@Service
public class BackupService {

    private static final Logger LOG = LoggerFactory.getLogger(BackupService.class);
    private static final DateTimeFormatter STAMP =
            DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC);

    private final AppProperties properties;

    public BackupService(AppProperties properties) {
        this.properties = properties;
    }

    public record BackupInfo(String name, long sizeBytes, Instant createdAt) {
    }

    public List<BackupInfo> list(long serverId) {
        Path directory = directory(serverId);
        if (!Files.isDirectory(directory)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(directory)) {
            return files.filter(Files::isRegularFile)
                    .filter(file -> file.getFileName().toString().endsWith(".zip"))
                    .map(file -> new BackupInfo(file.getFileName().toString(), size(file), created(file)))
                    .sorted(Comparator.comparing(BackupInfo::createdAt).reversed())
                    .toList();
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not list backups", exception);
        }
    }

    public BackupInfo create(ServerInstance instance) {
        Path source = ServerPaths.of(properties, instance);
        if (!Files.isDirectory(source)) {
            throw ApiException.badRequest("The server directory does not exist yet");
        }
        Path directory = directory(instance.id());
        try {
            Files.createDirectories(directory);
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not create the backup directory", exception);
        }
        String name = "backup-" + STAMP.format(Instant.now()) + ".zip";
        Path target = directory.resolve(name);
        if (Files.exists(target)) {
            target = directory.resolve("backup-" + STAMP.format(Instant.now()) + "-" + System.nanoTime() + ".zip");
        }

        Path finalTarget = target;
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(finalTarget,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING))) {
            try (Stream<Path> walk = Files.walk(source)) {
                for (Path path : walk.filter(Files::isRegularFile).toList()) {
                    if (path.startsWith(directory)) {
                        continue;
                    }
                    ZipEntry entry = new ZipEntry(source.relativize(path).toString().replace('\\', '/'));
                    entry.setLastModifiedTime(FileTime.fromMillis(Files.getLastModifiedTime(path).toMillis()));
                    zip.putNextEntry(entry);
                    Files.copy(path, zip);
                    zip.closeEntry();
                }
            }
        } catch (IOException exception) {
            try {
                Files.deleteIfExists(finalTarget);
            } catch (IOException ignored) {
                // Best effort cleanup of the partial archive.
            }
            throw new UncheckedIOException("Could not create the backup", exception);
        }
        LOG.info("backup_created serverId={} name={} size={}", instance.id(), name, size(finalTarget));
        return new BackupInfo(finalTarget.getFileName().toString(), size(finalTarget), created(finalTarget));
    }

    public Path path(long serverId, String name) {
        Path directory = directory(serverId);
        Path candidate = directory.resolve(name).normalize();
        if (!candidate.startsWith(directory) || !name.matches("[A-Za-z0-9._-]{1,128}\\.zip")) {
            throw ApiException.badRequest("Invalid backup name");
        }
        if (!Files.isRegularFile(candidate)) {
            throw ApiException.notFound("Backup not found: " + name);
        }
        return candidate;
    }

    public void delete(long serverId, String name) {
        Path file = path(serverId, name);
        try {
            Files.delete(file);
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not delete the backup", exception);
        }
    }

    /** Keeps the newest {@code retain} archives for a server. */
    public void prune(long serverId, int retain) {
        if (retain <= 0) {
            return;
        }
        List<BackupInfo> backups = list(serverId);
        for (BackupInfo backup : backups.subList(Math.min(retain, backups.size()), backups.size())) {
            try {
                Files.deleteIfExists(directory(serverId).resolve(backup.name()));
            } catch (IOException exception) {
                LOG.warn("backup_prune_failed serverId={} name={}", serverId, backup.name());
            }
        }
    }

    private Path directory(long serverId) {
        return Path.of(properties.getDataDir()).toAbsolutePath().normalize()
                .resolve("backups").resolve(Long.toString(serverId));
    }

    private long size(Path file) {
        try {
            return Files.size(file);
        } catch (IOException exception) {
            return 0;
        }
    }

    private Instant created(Path file) {
        try {
            return Files.getLastModifiedTime(file).toInstant();
        } catch (IOException exception) {
            return Instant.EPOCH;
        }
    }

}
