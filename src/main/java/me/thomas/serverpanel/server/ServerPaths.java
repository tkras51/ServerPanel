package me.thomas.serverpanel.server;

import me.thomas.serverpanel.config.AppProperties;
import me.thomas.serverpanel.web.ApiException;

import java.nio.file.Path;

public final class ServerPaths {

    private ServerPaths() {
    }

    public static Path serversRoot(AppProperties properties) {
        return Path.of(properties.getServersDir()).toAbsolutePath().normalize();
    }

    public static Path of(AppProperties properties, ServerInstance instance) {
        Path root = serversRoot(properties);
        Path directory = root.resolve(instance.directory()).normalize();
        if (!directory.startsWith(root) || directory.equals(root)) {
            throw ApiException.badRequest("Server directory escapes the managed servers root");
        }
        return directory;
    }
}
