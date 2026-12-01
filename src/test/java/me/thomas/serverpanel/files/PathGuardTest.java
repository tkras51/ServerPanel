package me.thomas.serverpanel.files;

import me.thomas.serverpanel.web.ApiException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PathGuardTest {

    @Test
    void resolvesNestedPathsInsideTheRoot(@TempDir Path root) throws IOException {
        Files.createDirectories(root.resolve("plugins"));
        Path resolved = PathGuard.resolve(root, "plugins/essentials.jar");
        assertTrue(resolved.startsWith(root));
        assertEquals("plugins/essentials.jar", PathGuard.relative(root, resolved));
    }

    @Test
    void rejectsParentTraversal(@TempDir Path root) {
        assertThrows(ApiException.class, () -> PathGuard.resolve(root, "../../etc/passwd"));
        assertThrows(ApiException.class, () -> PathGuard.resolve(root, "plugins/../../../secret"));
    }

    @Test
    void rejectsAbsolutePaths(@TempDir Path root) {
        assertThrows(ApiException.class, () -> PathGuard.resolve(root, "/etc/passwd"));
        assertThrows(ApiException.class, () -> PathGuard.resolve(root, "C:/Windows/system32"));
    }

    @Test
    void rejectsSymlinksThatEscapeTheRoot(@TempDir Path root, @TempDir Path outside) throws IOException {
        Files.createDirectories(outside);
        Files.writeString(outside.resolve("secret.txt"), "top secret");
        try {
            Files.createSymbolicLink(root.resolve("escape"), outside);
        } catch (IOException | UnsupportedOperationException exception) {
            return; // File system without symlink support.
        }
        assertThrows(ApiException.class, () -> PathGuard.resolve(root, "escape/secret.txt"));
    }

    @Test
    void treatsTheRootAsAnEmptyRelativePath(@TempDir Path root) throws IOException {
        // Compare against the real path: on Windows the temp directory is handed out in 8.3
        // short form (RUNNER~1) while PathGuard resolves the long name.
        Path realRoot = root.toRealPath();
        assertEquals(realRoot, PathGuard.resolve(root, ""));
        assertEquals(realRoot, PathGuard.resolve(root, null));
    }
}
