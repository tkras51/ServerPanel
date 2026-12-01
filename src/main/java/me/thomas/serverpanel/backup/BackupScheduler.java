package me.thomas.serverpanel.backup;

import me.thomas.serverpanel.config.AppProperties;
import me.thomas.serverpanel.server.ServerInstance;
import me.thomas.serverpanel.server.ServerService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Automatic backups are opt-in. Every hour the scheduler checks whether each server's newest
 * archive is older than the configured interval before creating another one.
 */
@Component
public class BackupScheduler {

    private static final Logger LOG = LoggerFactory.getLogger(BackupScheduler.class);

    private final AppProperties properties;
    private final ServerService serverService;
    private final BackupService backupService;

    public BackupScheduler(AppProperties properties, ServerService serverService, BackupService backupService) {
        this.properties = properties;
        this.serverService = serverService;
        this.backupService = backupService;
    }

    @Scheduled(fixedRate = 3_600_000, initialDelay = 60_000)
    public void run() {
        if (!properties.getBackup().isEnabled()) {
            return;
        }
        Instant cutoff = Instant.now().minus(properties.getBackup().getInterval());
        for (ServerInstance instance : serverService.list()) {
            try {
                List<BackupService.BackupInfo> existing = backupService.list(instance.id());
                Optional<Instant> newest = existing.stream()
                        .map(BackupService.BackupInfo::createdAt)
                        .max(Instant::compareTo);
                if (newest.isPresent() && newest.get().isAfter(cutoff)) {
                    continue;
                }
                backupService.create(instance);
                backupService.prune(instance.id(), properties.getBackup().getRetain());
            } catch (RuntimeException exception) {
                LOG.warn("scheduled_backup_failed serverId={} name={} reason={}",
                        instance.id(), instance.name(), exception.getMessage());
            }
        }
    }
}
