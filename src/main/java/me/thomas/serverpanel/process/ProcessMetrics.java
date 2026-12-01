package me.thomas.serverpanel.process;

import me.thomas.serverpanel.platform.Platform;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Resident memory of a child process. There is no portable Java API for this, so each platform
 * gets its own probe: {@code /proc/<pid>/status} on Linux, {@code ps} on the other Unix systems
 * and {@code tasklist} on Windows.
 *
 * <p>Sampling must never break the scheduler, so every failure — a process that exited between
 * the sample and the probe, a missing system tool, a timeout — reports {@code 0} instead of
 * throwing.</p>
 */
final class ProcessMetrics {

    private static final long KILOBYTE = 1024L;

    private ProcessMetrics() {
    }

    static long residentBytes(long pid) {
        if (pid <= 0) {
            return 0;
        }
        if (Platform.isLinux()) {
            long bytes = linuxResidentBytes(pid);
            if (bytes > 0) {
                return bytes;
            }
        }
        if (Platform.isWindows()) {
            return windowsResidentBytes(pid);
        }
        return unixResidentBytes(pid);
    }

    private static long linuxResidentBytes(long pid) {
        Path status = Path.of("/proc", Long.toString(pid), "status");
        if (!Files.isReadable(status)) {
            return 0;
        }
        try {
            for (String line : Files.readAllLines(status)) {
                if (line.startsWith("VmRSS:")) {
                    String digits = onlyDigits(line);
                    return digits.isEmpty() ? 0 : Long.parseLong(digits) * KILOBYTE;
                }
            }
        } catch (IOException | RuntimeException ignored) {
            // The process exited between the readability check and the read.
        }
        return 0;
    }

    /** {@code ps -o rss= -p <pid>} prints the resident set size in kilobytes. */
    private static long unixResidentBytes(long pid) {
        List<String> output = run("ps", "-o", "rss=", "-p", Long.toString(pid));
        for (String line : output) {
            String digits = onlyDigits(line);
            if (!digits.isEmpty()) {
                return Long.parseLong(digits) * KILOBYTE;
            }
        }
        return 0;
    }

    /** {@code tasklist} prints a CSV row whose last cell is memory such as {@code 512,345 K}. */
    private static long windowsResidentBytes(long pid) {
        List<String> output = run("tasklist", "/FI", "PID eq " + pid, "/FO", "CSV", "/NH");
        for (String line : output) {
            String[] cells = line.split("\",\"");
            if (cells.length < 5) {
                continue;
            }
            String memory = cells[cells.length - 1].replace("\"", "").strip();
            if (memory.isEmpty()) {
                continue;
            }
            char unit = Character.toUpperCase(memory.charAt(memory.length() - 1));
            if (unit != 'K' && unit != 'M') {
                continue;
            }
            String digits = onlyDigits(memory.substring(0, memory.length() - 1));
            if (digits.isEmpty()) {
                continue;
            }
            long value = Long.parseLong(digits);
            // Thousands separators vary by locale, so they are stripped above.
            return unit == 'M' ? value * KILOBYTE * KILOBYTE : value * KILOBYTE;
        }
        return 0;
    }

    /** Runs a short-lived probe command and returns its stripped, non-empty output lines. */
    private static List<String> run(String... command) {
        Process probe = null;
        try {
            probe = new ProcessBuilder(command).redirectErrorStream(true).start();
            List<String> lines;
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(probe.getInputStream(), StandardCharsets.UTF_8))) {
                lines = reader.lines().map(String::strip).filter(line -> !line.isEmpty()).toList();
            }
            if (!probe.waitFor(2, TimeUnit.SECONDS)) {
                probe.destroyForcibly();
            }
            return lines;
        } catch (IOException exception) {
            return List.of();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return List.of();
        } finally {
            if (probe != null && probe.isAlive()) {
                probe.destroyForcibly();
            }
        }
    }

    private static String onlyDigits(String value) {
        return value.replaceAll("[^0-9]", "");
    }
}
