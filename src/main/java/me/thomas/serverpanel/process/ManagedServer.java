package me.thomas.serverpanel.process;

import java.io.IOException;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * Mutable state for one child process. All fields are volatile because the reader thread, the
 * exit watcher and the scheduler all touch this object, and the console buffer is guarded so a
 * reader never sees a half-updated history.
 */
final class ManagedServer {

    private final long serverId;
    private final Process process;
    private final Writer stdin;
    private final Deque<String> history = new ArrayDeque<>();
    private final int historyLimit;
    private final Object stdinLock = new Object();
    private final Object historyLock = new Object();

    private volatile ServerStatus status = ServerStatus.STARTING;
    private volatile boolean expectedStop;
    private volatile boolean startupWarned;
    private volatile Instant startedAt = Instant.now();
    private volatile int players;
    private volatile int maxPlayers = 20;
    private volatile double tps = 20.0;
    private volatile double cpuLoad;
    private volatile long memoryBytes;
    private long lastCpuNanos;
    private long lastCpuSampleNanos = System.nanoTime();
    private volatile Integer exitCode;

    ManagedServer(long serverId, Process process, Writer stdin, int historyLimit) {
        this.serverId = serverId;
        this.process = process;
        this.stdin = stdin;
        this.historyLimit = historyLimit;
    }

    long serverId() {
        return serverId;
    }

    Process process() {
        return process;
    }

    boolean isAlive() {
        return process.isAlive();
    }

    ServerStatus status() {
        return status;
    }

    void status(ServerStatus status) {
        this.status = status;
    }

    boolean expectedStop() {
        return expectedStop;
    }

    void markExpectedStop() {
        this.expectedStop = true;
        this.status = ServerStatus.STOPPING;
    }

    Instant startedAt() {
        return startedAt;
    }

    void startedNow() {
        this.startedAt = Instant.now();
    }

    int players() {
        return players;
    }

    void playerJoined() {
        players = Math.min(maxPlayers, players + 1);
    }

    void playerLeft() {
        players = Math.max(0, players - 1);
    }

    int maxPlayers() {
        return maxPlayers;
    }

    void maxPlayers(int maxPlayers) {
        this.maxPlayers = maxPlayers;
    }

    double tps() {
        return tps;
    }

    void tps(double tps) {
        this.tps = tps;
    }

    double cpuLoad() {
        return cpuLoad;
    }

    long memoryBytes() {
        return memoryBytes;
    }

    Integer exitCode() {
        return exitCode;
    }

    void exitCode(int code) {
        this.exitCode = code;
    }

    boolean startupWarned() {
        return startupWarned;
    }

    void startupWarned(boolean warned) {
        this.startupWarned = warned;
    }

    long uptimeSeconds() {
        if (startedAt == null) {
            return 0;
        }
        return Math.max(0, Duration.between(startedAt, Instant.now()).toSeconds());
    }

    void append(String line) {
        synchronized (historyLock) {
            history.addLast(line);
            while (history.size() > historyLimit) {
                history.removeFirst();
            }
        }
    }

    List<String> history(int limit) {
        synchronized (historyLock) {
            int skip = Math.max(0, history.size() - Math.max(0, limit));
            List<String> lines = new ArrayList<>(Math.max(0, history.size() - skip));
            int index = 0;
            for (String line : history) {
                if (index++ >= skip) {
                    lines.add(line);
                }
            }
            return lines;
        }
    }

    void write(String command) throws IOException {
        synchronized (stdinLock) {
            stdin.write(command);
            stdin.write(System.lineSeparator());
            stdin.flush();
        }
    }

    /** Samples CPU usage and resident memory, both relative to the last sample. */
    void sample() {
        ProcessHandle handle = process.toHandle();
        long cpuNanos = handle.info().totalCpuDuration().map(Duration::toNanos).orElse(0L);
        long now = System.nanoTime();
        long elapsed = now - lastCpuSampleNanos;
        if (elapsed > 0 && lastCpuNanos > 0) {
            double fraction = (cpuNanos - lastCpuNanos) / (double) elapsed;
            cpuLoad = Math.max(0, Math.min(1.5, fraction));
        }
        lastCpuNanos = cpuNanos;
        lastCpuSampleNanos = now;
        memoryBytes = readResidentBytes(process.pid());
    }

    private long readResidentBytes(long pid) {
        Path status = Path.of("/proc", Long.toString(pid), "status");
        if (!Files.isReadable(status)) {
            return 0;
        }
        try {
            for (String line : Files.readAllLines(status)) {
                if (line.startsWith("VmRSS:")) {
                    String digits = line.replaceAll("[^0-9]", "");
                    return digits.isEmpty() ? 0 : Long.parseLong(digits) * 1024L;
                }
            }
        } catch (IOException | RuntimeException ignored) {
            // Process exited between the check and the read.
        }
        return 0;
    }
}
