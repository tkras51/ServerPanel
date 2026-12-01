package me.thomas.serverpanel.process;

public record RuntimeInfo(ServerStatus status, int players, int maxPlayers, double tps, long uptimeSeconds,
                          double cpuLoad, long memoryBytes, Long pid) {

    public static RuntimeInfo offline() {
        return new RuntimeInfo(ServerStatus.STOPPED, 0, 0, 0, 0, 0, 0, null);
    }
}
