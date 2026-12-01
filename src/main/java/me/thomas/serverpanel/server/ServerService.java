package me.thomas.serverpanel.server;

import me.thomas.serverpanel.config.AppProperties;
import me.thomas.serverpanel.process.ProcessManager;
import me.thomas.serverpanel.web.ApiException;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

@Service
public class ServerService {

    private static final String DEFAULT_JAR = "server.jar";

    private final ServerRepository repository;
    private final AppProperties properties;
    private final ProcessManager processManager;

    public ServerService(ServerRepository repository, AppProperties properties, ProcessManager processManager) {
        this.repository = repository;
        this.properties = properties;
        this.processManager = processManager;
    }

    public List<ServerInstance> list() {
        return repository.findAll();
    }

    public Optional<ServerInstance> find(long id) {
        return repository.findById(id);
    }

    public ServerInstance get(long id) {
        return repository.findById(id).orElseThrow(() -> ApiException.notFound("Server " + id + " does not exist"));
    }

    public Path directory(ServerInstance instance) {
        return ServerPaths.of(properties, instance);
    }

    public ServerInstance create(String name, ServerType type, Integer memoryMb, Integer port,
                                 String jarFile, String javaArgs, boolean autoStart) {
        String cleanedName = name.trim();
        if (repository.findByName(cleanedName).isPresent()) {
            throw ApiException.conflict("A server named '" + cleanedName + "' already exists");
        }
        String cleanedJar = normaliseJar(jarFile);
        int memory = memoryMb == null ? 2048 : memoryMb;
        int assignedPort = port == null ? 25565 : port;

        long id = repository.insert(cleanedName, type, cleanedName.toLowerCase(Locale.ROOT), cleanedJar,
                javaArgs == null ? "" : javaArgs.trim(), memory, assignedPort, autoStart, Instant.now());

        ServerInstance created = repository.findById(id).orElseThrow();
        try {
            Path directory = directory(created);
            Files.createDirectories(directory.resolve("plugins"));
            Files.createDirectories(directory.resolve("logs"));
            writeIfMissing(directory.resolve("eula.txt"), """
                    # Written by ServerPanel. Accepting the Minecraft EULA means you agree to
                    # https://aka.ms/MinecraftEULA
                    eula=true
                    """);
            writeIfMissing(directory.resolve("server.properties"), """
                    server-port=%d
                    motd=%s
                    level-name=world
                    max-players=20
                    online-mode=true
                    enable-rcon=false
                    """.formatted(assignedPort, cleanedName));
        } catch (IOException exception) {
            repository.delete(id);
            throw new UncheckedIOException("Could not prepare the server directory", exception);
        }
        return created;
    }

    public ServerInstance update(long id, Integer memoryMb, Integer port, String jarFile,
                                 String javaArgs, Boolean autoStart) {
        ServerInstance current = get(id);
        String cleanedJar = jarFile == null ? current.jarFile() : normaliseJar(jarFile);
        ServerInstance updated = new ServerInstance(current.id(), current.name(), current.type(),
                current.directory(), cleanedJar,
                javaArgs == null ? current.javaArgs() : javaArgs.trim(),
                memoryMb == null ? current.memoryMb() : memoryMb,
                port == null ? current.port() : port,
                autoStart == null ? current.autoStart() : autoStart,
                current.createdAt());
        repository.update(updated);
        return updated;
    }

    public void delete(long id, boolean deleteFiles) {
        ServerInstance instance = get(id);
        if (processManager.isActive(id)) {
            processManager.stop(instance);
            processManager.awaitStop(id, properties.getStopTimeout().plusSeconds(5));
        }
        repository.delete(id);
        if (deleteFiles) {
            deleteRecursively(directory(instance));
        }
    }

    public ServerInstance save(ServerInstance instance) {
        repository.update(instance);
        return instance;
    }

    private String normaliseJar(String jarFile) {
        if (jarFile == null || jarFile.isBlank()) {
            return DEFAULT_JAR;
        }
        String cleaned = jarFile.trim();
        if (!cleaned.matches("[A-Za-z0-9._-]{1,64}")) {
            throw ApiException.badRequest("The jar file must be a plain file name without directories");
        }
        return cleaned;
    }

    private void writeIfMissing(Path file, String content) throws IOException {
        if (Files.notExists(file)) {
            Files.writeString(file, content);
        }
    }

    private void deleteRecursively(Path directory) {
        if (Files.notExists(directory)) {
            return;
        }
        try (var paths = Files.walk(directory)) {
            paths.sorted((a, b) -> b.getNameCount() - a.getNameCount()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException exception) {
                    throw new UncheckedIOException(exception);
                }
            });
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not delete " + directory, exception);
        }
    }
}
