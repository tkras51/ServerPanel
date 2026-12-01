package me.thomas.serverpanel.process;

import jakarta.annotation.PreDestroy;
import me.thomas.serverpanel.config.AppProperties;
import me.thomas.serverpanel.server.ServerInstance;
import me.thomas.serverpanel.server.ServerPaths;
import me.thomas.serverpanel.web.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * Owns every child Minecraft process. Starting, stopping and restarting happen off the request
 * thread on virtual threads, and the exit watcher is what turns an unexpected death into a
 * reported crash rather than a server that silently looks stopped.
 */
@Service
public class ProcessManager {

    private static final Logger LOG = LoggerFactory.getLogger(ProcessManager.class);
    private static final Pattern ANSI = Pattern.compile("\u001B\\[[;\\d?]*[ -/]*[@-~]");

    private final Map<Long, ManagedServer> processes = new ConcurrentHashMap<>();
    /** Last state of servers that are no longer running, so a crash stays visible. */
    private final Map<Long, RuntimeInfo> lastStates = new ConcurrentHashMap<>();
    private final AppProperties properties;
    private final ConsoleHub hub;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    public ProcessManager(AppProperties properties, ConsoleHub hub) {
        this.properties = properties;
        this.hub = hub;
    }

    public synchronized void start(ServerInstance instance) {
        ManagedServer existing = processes.get(instance.id());
        if (existing != null && existing.isAlive()) {
            throw ApiException.conflict("Server '" + instance.name() + "' is already running");
        }
        processes.remove(instance.id());
        lastStates.remove(instance.id());

        Path directory = ServerPaths.of(properties, instance);
        if (!Files.isDirectory(directory)) {
            throw ApiException.badRequest("The server directory does not exist: " + directory);
        }
        Path jar = directory.resolve(instance.jarFile()).normalize();
        if (!jar.startsWith(directory) || !Files.isRegularFile(jar)) {
            throw ApiException.badRequest("Server jar '" + instance.jarFile()
                    + "' was not found. Upload it with the file manager first.");
        }

        try {
            acceptEula(directory);
            ProcessBuilder builder = new ProcessBuilder(buildCommand(instance))
                    .directory(directory.toFile())
                    .redirectErrorStream(true);
            Process process = builder.start();
            Writer stdin = new BufferedWriter(new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8));
            ManagedServer managed = new ManagedServer(instance.id(), process, stdin, properties.getConsoleHistory());
            managed.startedNow();
            processes.put(instance.id(), managed);

            LOG.info("server_start id={} name={} pid={} memoryMb={}",
                    instance.id(), instance.name(), process.pid(), instance.memoryMb());
            emit(managed, "[ServerPanel] Starting " + instance.name() + " (" + instance.memoryMb() + " MB)");
            hub.sendStatus(instance.id(), info(instance.id()));

            executor.submit(() -> pumpOutput(managed));
            executor.submit(() -> watchExit(instance, managed));
        } catch (IOException exception) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR,
                    "Could not start the server: " + exception.getMessage());
        }
    }

    public void stop(ServerInstance instance) {
        ManagedServer managed = processes.get(instance.id());
        if (managed == null || !managed.isAlive()) {
            return;
        }
        managed.markExpectedStop();
        LOG.info("server_stop_requested id={} name={}", instance.id(), instance.name());
        hub.sendStatus(instance.id(), info(instance.id()));
        executor.submit(() -> shutdownGracefully(managed, properties.getStopTimeout()));
    }

    public void restart(ServerInstance instance) {
        ManagedServer managed = processes.get(instance.id());
        if (managed == null || !managed.isAlive()) {
            start(instance);
            return;
        }
        managed.markExpectedStop();
        hub.sendNotice(instance.id(), "Restart requested");
        executor.submit(() -> {
            shutdownGracefully(managed, properties.getStopTimeout());
            processes.remove(instance.id(), managed);
            try {
                start(instance);
            } catch (RuntimeException exception) {
                LOG.warn("server_restart_failed id={} reason={}", instance.id(), exception.getMessage());
                hub.sendLine(instance.id(), "[ServerPanel] Restart failed: " + exception.getMessage());
            }
        });
    }

    public void kill(ServerInstance instance) {
        ManagedServer managed = processes.get(instance.id());
        if (managed == null || !managed.isAlive()) {
            return;
        }
        managed.markExpectedStop();
        managed.process().destroyForcibly();
        LOG.warn("server_killed id={} name={}", instance.id(), instance.name());
    }

    public void sendCommand(long serverId, String command) {
        ManagedServer managed = processes.get(serverId);
        if (managed == null || !managed.isAlive()) {
            throw ApiException.conflict("The server is not running");
        }
        String cleaned = command == null ? "" : command.replaceAll("[\\r\\n]", " ").strip();
        if (cleaned.isEmpty()) {
            throw ApiException.badRequest("The command is empty");
        }
        if (cleaned.length() > 1000) {
            throw ApiException.badRequest("Commands are limited to 1000 characters");
        }
        try {
            managed.write(cleaned);
            emit(managed, "> " + cleaned);
        } catch (IOException exception) {
            throw new ApiException(HttpStatus.CONFLICT, "The server console is closed");
        }
    }

    public RuntimeInfo info(long serverId) {
        ManagedServer managed = processes.get(serverId);
        if (managed == null) {
            return lastStates.getOrDefault(serverId, RuntimeInfo.offline());
        }
        return new RuntimeInfo(managed.status(), managed.players(), managed.maxPlayers(), managed.tps(),
                managed.uptimeSeconds(), managed.cpuLoad(), managed.memoryBytes(),
                managed.isAlive() ? managed.process().pid() : null);
    }

    public List<String> history(long serverId, int limit) {
        ManagedServer managed = processes.get(serverId);
        return managed == null ? List.of() : managed.history(limit);
    }

    public boolean isActive(long serverId) {
        ManagedServer managed = processes.get(serverId);
        return managed != null && managed.isAlive();
    }

    /** Blocks until the server process is gone or the deadline passes. Used before deleting files. */
    public void awaitStop(long serverId, Duration timeout) {
        Instant deadline = Instant.now().plus(timeout);
        while (isActive(serverId) && Instant.now().isBefore(deadline)) {
            try {
                Thread.sleep(100);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    @Scheduled(fixedRate = 2000)
    public void sampleAll() {
        for (ManagedServer managed : processes.values()) {
            if (!managed.isAlive()) {
                continue;
            }
            managed.sample();
            if (managed.status() == ServerStatus.STARTING && !managed.startupWarned()) {
                Duration elapsed = Duration.between(managed.startedAt(), Instant.now());
                if (elapsed.compareTo(properties.getStartupTimeout()) > 0) {
                    managed.startupWarned(true);
                    managed.status(ServerStatus.RUNNING);
                    emit(managed, "[ServerPanel] No startup confirmation after "
                            + properties.getStartupTimeout().toSeconds()
                            + "s; treating the server as running.");
                }
            }
            hub.sendStatus(managed.serverId(), info(managed.serverId()));
        }
    }

    @PreDestroy
    public void shutdown() {
        for (ManagedServer managed : processes.values()) {
            try {
                managed.markExpectedStop();
                managed.write("stop");
            } catch (IOException ignored) {
                // Process may already be gone.
            }
        }
        for (ManagedServer managed : processes.values()) {
            if (!await(managed.process(), Duration.ofSeconds(5))) {
                managed.process().destroyForcibly();
            }
        }
        executor.shutdownNow();
    }

    private void pumpOutput(ManagedServer managed) {
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(managed.process().getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                String cleaned = ANSI.matcher(line).replaceAll("").stripTrailing();
                managed.append(cleaned);
                hub.sendLine(managed.serverId(), cleaned);
                LogParser.parse(cleaned).ifPresent(event -> apply(managed, event));
            }
        } catch (IOException exception) {
            LOG.debug("console_reader_closed id={} reason={}", managed.serverId(), exception.getMessage());
        }
    }

    private void apply(ManagedServer managed, LogParser.LogEvent event) {
        if (event.joined()) {
            managed.playerJoined();
        }
        if (event.left()) {
            managed.playerLeft();
        }
        if (event.maxPlayers() != null) {
            managed.maxPlayers(event.maxPlayers());
        }
        if (event.tps() != null) {
            managed.tps(event.tps());
        }
        if (event.ready() && managed.status() == ServerStatus.STARTING) {
            managed.status(ServerStatus.RUNNING);
            emit(managed, "[ServerPanel] Server is ready.");
        }
    }

    private void watchExit(ServerInstance instance, ManagedServer managed) {
        int code;
        try {
            code = managed.process().waitFor();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return;
        }
        managed.exitCode(code);
        processes.remove(instance.id(), managed);
        boolean crashed = !managed.expectedStop();
        ServerStatus finalStatus = crashed ? ServerStatus.CRASHED : ServerStatus.STOPPED;
        managed.status(finalStatus);
        lastStates.put(instance.id(), new RuntimeInfo(finalStatus, 0, managed.maxPlayers(), 0,
                managed.uptimeSeconds(), 0, 0, null));

        String message = crashed
                ? "[ServerPanel] Process exited unexpectedly with code " + code + "."
                : "[ServerPanel] Server stopped.";
        hub.sendLine(instance.id(), message);
        hub.sendStatus(instance.id(), info(instance.id()));
        if (crashed) {
            LOG.warn("server_crashed id={} name={} exitCode={}", instance.id(), instance.name(), code);
        } else {
            LOG.info("server_stopped id={} name={} exitCode={}", instance.id(), instance.name(), code);
        }
    }

    private void shutdownGracefully(ManagedServer managed, Duration timeout) {
        try {
            managed.write("stop");
        } catch (IOException exception) {
            LOG.debug("console_write_failed id={} reason={}", managed.serverId(), exception.getMessage());
        }
        if (await(managed.process(), timeout)) {
            return;
        }
        LOG.warn("server_stop_timeout id={} forcing", managed.serverId());
        managed.process().destroy();
        if (!await(managed.process(), Duration.ofSeconds(5))) {
            managed.process().destroyForcibly();
        }
    }

    private boolean await(Process process, Duration timeout) {
        try {
            return process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return !process.isAlive();
        }
    }

    private void emit(ManagedServer managed, String line) {
        managed.append(line);
        hub.sendLine(managed.serverId(), line);
    }

    private List<String> buildCommand(ServerInstance instance) {
        List<String> command = new ArrayList<>();
        command.add(properties.getJavaCommand());
        command.add("-Xms" + instance.memoryMb() + "M");
        command.add("-Xmx" + instance.memoryMb() + "M");
        if (instance.javaArgs() != null && !instance.javaArgs().isBlank()) {
            command.addAll(Arrays.asList(instance.javaArgs().trim().split("\\s+")));
        }
        command.add("-jar");
        command.add(instance.jarFile());
        command.add("nogui");
        return command;
    }

    /** The panel only launches servers whose EULA has been accepted by the operator. */
    private void acceptEula(Path directory) throws IOException {
        Path eula = directory.resolve("eula.txt");
        if (Files.notExists(eula)) {
            Files.writeString(eula, "eula=true\n");
        }
    }
}
