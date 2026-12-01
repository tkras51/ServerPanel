package me.thomas.serverpanel.auth;

public enum Role {

    VIEWER(1),
    OPERATOR(2),
    ADMIN(3);

    private final int level;

    Role(int level) {
        this.level = level;
    }

    public int level() {
        return level;
    }

    public boolean atLeast(Role other) {
        return level >= other.level;
    }

    public boolean canOperate() {
        return this.atLeast(OPERATOR);
    }
}
