package me.thomas.serverpanel.monitor;

import me.thomas.serverpanel.config.AppProperties;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.Path;

@Service
public class SystemMonitor {

    private final AppProperties properties;

    public SystemMonitor(AppProperties properties) {
        this.properties = properties;
    }

    public record SystemInfo(String os, String arch, int processors, double cpuLoad, long totalMemory,
                             long freeMemory, long diskTotal, long diskFree, long panelUptimeSeconds) {
    }

    public SystemInfo snapshot() {
        java.lang.management.OperatingSystemMXBean base = ManagementFactory.getOperatingSystemMXBean();
        double cpuLoad = -1;
        long totalMemory = Runtime.getRuntime().maxMemory();
        long freeMemory = Runtime.getRuntime().freeMemory();
        if (base instanceof com.sun.management.OperatingSystemMXBean sun) {
            cpuLoad = sun.getCpuLoad();
            totalMemory = sun.getTotalMemorySize();
            freeMemory = sun.getFreeMemorySize();
        }
        long diskTotal = 0;
        long diskFree = 0;
        try {
            Path data = Path.of(properties.getDataDir()).toAbsolutePath();
            Files.createDirectories(data);
            FileStore store = Files.getFileStore(data);
            diskTotal = store.getTotalSpace();
            diskFree = store.getUsableSpace();
        } catch (IOException ignored) {
            // Disk metrics are best effort.
        }
        return new SystemInfo(System.getProperty("os.name"), System.getProperty("os.arch"),
                Runtime.getRuntime().availableProcessors(), cpuLoad, totalMemory, freeMemory,
                diskTotal, diskFree, ManagementFactory.getRuntimeMXBean().getUptime() / 1000);
    }
}
