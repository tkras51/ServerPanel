package me.thomas.serverpanel.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Everything the panel can be tuned with, bound from the {@code serverpanel.*} keys in
 * {@code application.yml} or the matching environment variables.
 */
@ConfigurationProperties(prefix = "serverpanel")
public class AppProperties {

    private String dataDir = "data";
    private String serversDir = "servers";
    private String javaCommand = "java";
    private String adminPassword = "";
    private Duration sessionTtl = Duration.ofDays(7);
    private Duration stopTimeout = Duration.ofSeconds(30);
    private Duration startupTimeout = Duration.ofMinutes(3);
    private int consoleHistory = 500;
    private boolean secureCookies = false;
    private final Backup backup = new Backup();

    public static class Backup {

        private boolean enabled = false;
        private Duration interval = Duration.ofHours(24);
        private int retain = 7;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public Duration getInterval() {
            return interval;
        }

        public void setInterval(Duration interval) {
            this.interval = interval;
        }

        public int getRetain() {
            return retain;
        }

        public void setRetain(int retain) {
            this.retain = retain;
        }
    }

    public String getDataDir() {
        return dataDir;
    }

    public void setDataDir(String dataDir) {
        this.dataDir = dataDir;
    }

    public String getServersDir() {
        return serversDir;
    }

    public void setServersDir(String serversDir) {
        this.serversDir = serversDir;
    }

    public String getJavaCommand() {
        return javaCommand;
    }

    public void setJavaCommand(String javaCommand) {
        this.javaCommand = javaCommand;
    }

    public String getAdminPassword() {
        return adminPassword;
    }

    public void setAdminPassword(String adminPassword) {
        this.adminPassword = adminPassword;
    }

    public Duration getSessionTtl() {
        return sessionTtl;
    }

    public void setSessionTtl(Duration sessionTtl) {
        this.sessionTtl = sessionTtl;
    }

    public Duration getStopTimeout() {
        return stopTimeout;
    }

    public void setStopTimeout(Duration stopTimeout) {
        this.stopTimeout = stopTimeout;
    }

    public Duration getStartupTimeout() {
        return startupTimeout;
    }

    public void setStartupTimeout(Duration startupTimeout) {
        this.startupTimeout = startupTimeout;
    }

    public int getConsoleHistory() {
        return consoleHistory;
    }

    public void setConsoleHistory(int consoleHistory) {
        this.consoleHistory = consoleHistory;
    }

    public boolean isSecureCookies() {
        return secureCookies;
    }

    public void setSecureCookies(boolean secureCookies) {
        this.secureCookies = secureCookies;
    }

    public Backup getBackup() {
        return backup;
    }
}
