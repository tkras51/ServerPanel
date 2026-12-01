package me.thomas.serverpanel.server;

import java.time.Instant;

public record ServerInstance(long id, String name, ServerType type, String directory, String jarFile,
                             String javaArgs, int memoryMb, int port, boolean autoStart, Instant createdAt) {
}
