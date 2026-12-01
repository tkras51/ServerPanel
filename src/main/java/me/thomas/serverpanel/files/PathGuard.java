package me.thomas.serverpanel.files;

import me.thomas.serverpanel.web.ApiException;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;

/**
 * Resolves a client-supplied relative path inside a root directory, refusing anything that
 * leaves the root — including via {@code ..} or a symlink that points outside.
 */
public final class PathGuard {

    private PathGuard() {
    }

    public static Path resolve(Path root, String relative) {
        if (relative != null && relative.indexOf('\0') >= 0) {
            throw ApiException.badRequest("Invalid path");
        }
        Path normalizedRoot = root.toAbsolutePath().normalize();
        String cleaned = relative == null ? "" : relative.replace('\\', '/').strip();
        if (cleaned.startsWith("/") || cleaned.matches("^[A-Za-z]:.*")) {
            throw ApiException.badRequest("Paths must be relative to the server directory");
        }
        Path target = normalizedRoot.resolve(cleaned).normalize();
        if (!target.startsWith(normalizedRoot)) {
            throw ApiException.badRequest("Path escapes the server directory");
        }
        try {
            Path realRoot = Files.exists(normalizedRoot) ? normalizedRoot.toRealPath() : normalizedRoot;
            if (Files.exists(target)) {
                Path real = target.toRealPath();
                if (!real.startsWith(realRoot)) {
                    throw ApiException.badRequest("Path resolves outside the server directory");
                }
                return real;
            }
            Path parent = target.getParent();
            if (parent != null && Files.exists(parent)) {
                Path realParent = parent.toRealPath();
                if (!realParent.startsWith(realRoot)) {
                    throw ApiException.badRequest("Path resolves outside the server directory");
                }
            }
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not validate the path", exception);
        }
        return target;
    }

    /** Human-readable relative path for the API, using forward slashes. */
    public static String relative(Path root, Path target) {
        Path relative = root.toAbsolutePath().normalize().relativize(target.toAbsolutePath().normalize());
        String value = relative.toString().replace('\\', '/');
        return value.equals(".") ? "" : value;
    }

    static boolean exists(Path path) {
        return Files.exists(path, LinkOption.NOFOLLOW_LINKS);
    }
}
