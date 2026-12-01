package me.thomas.serverpanel.backup;

import me.thomas.serverpanel.config.AppProperties;
import me.thomas.serverpanel.server.ServerInstance;
import me.thomas.serverpanel.server.ServerType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BackupServiceTest {

    @Test
    void archivesEveryFileUnderTheServerDirectory(@TempDir Path temp) throws IOException {
        AppProperties properties = new AppProperties();
        properties.setDataDir(temp.resolve("data").toString());
        properties.setServersDir(temp.resolve("servers").toString());

        Path serverDirectory = temp.resolve("servers").resolve("survival");
        Files.createDirectories(serverDirectory.resolve("plugins"));
        Files.createDirectories(serverDirectory.resolve("world"));
        Files.writeString(serverDirectory.resolve("server.properties"), "motd=hello");
        Files.writeString(serverDirectory.resolve("plugins").resolve("EssentialsX.jar"), "jar-bytes");

        ServerInstance instance = new ServerInstance(7, "survival", ServerType.PAPER, "survival",
                "server.jar", "", 2048, 25565, false, Instant.now());

        BackupService service = new BackupService(properties);
        BackupService.BackupInfo backup = service.create(instance);

        Path archive = temp.resolve("data").resolve("backups").resolve("7").resolve(backup.name());
        assertTrue(Files.isRegularFile(archive));
        assertTrue(backup.sizeBytes() > 0);

        List<String> entries = new ArrayList<>();
        try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(archive))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                entries.add(entry.getName());
            }
        }
        assertTrue(entries.contains("server.properties"), "entries: " + entries);
        assertTrue(entries.contains("plugins/EssentialsX.jar"), "entries: " + entries);
        assertEquals(1, service.list(7).size());

        service.delete(7, backup.name());
        assertTrue(service.list(7).isEmpty());
    }
}
