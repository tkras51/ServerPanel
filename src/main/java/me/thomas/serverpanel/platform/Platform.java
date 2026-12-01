package me.thomas.serverpanel.platform;

import java.util.Locale;

/**
 * Which operating system the panel is running on. Everything that genuinely differs between
 * Linux, Windows and macOS is decided here rather than scattered through the code, so a new
 * platform only needs a branch in one class.
 */
public final class Platform {

    private static final String OS_NAME = System.getProperty("os.name", "unknown");
    private static final String OS_VERSION = System.getProperty("os.version", "");
    private static final String OS_ARCH = System.getProperty("os.arch", "unknown");
    private static final String LOWER_CASE_NAME = OS_NAME.toLowerCase(Locale.ROOT);

    private Platform() {
    }

    public static boolean isWindows() {
        return LOWER_CASE_NAME.startsWith("windows");
    }

    public static boolean isLinux() {
        return LOWER_CASE_NAME.contains("linux");
    }

    public static boolean isMac() {
        return LOWER_CASE_NAME.startsWith("mac") || LOWER_CASE_NAME.contains("darwin");
    }

    /** "Windows", "Linux", "macOS", or the raw {@code os.name} for anything else. */
    public static String family() {
        if (isWindows()) {
            return "Windows";
        }
        if (isLinux()) {
            return "Linux";
        }
        if (isMac()) {
            return "macOS";
        }
        return OS_NAME;
    }

    /** e.g. {@code Windows 11 10.0 on amd64}, used in logs, the system endpoint and tests. */
    public static String describe() {
        return OS_NAME + (OS_VERSION.isBlank() ? "" : " " + OS_VERSION) + " on " + OS_ARCH;
    }
}
