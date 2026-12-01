package me.thomas.serverpanel.server;

public enum ServerType {

    PAPER("Paper"),
    SPIGOT("Spigot"),
    FOLIA("Folia"),
    FABRIC("Fabric");

    private final String displayName;

    ServerType(String displayName) {
        this.displayName = displayName;
    }

    public String displayName() {
        return displayName;
    }
}
