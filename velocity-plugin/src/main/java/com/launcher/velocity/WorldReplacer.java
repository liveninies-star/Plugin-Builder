package com.launcher.velocity;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.logging.Logger;

/**
 * Removes the existing Minecraft world from the server directory
 * and installs the newly extracted world in its place.
 *
 * The world directory name is derived from the server's configured level-name
 * (passed in at call time from PluginConfig) rather than being hardcoded,
 * so it always matches what Minecraft actually looks for.
 */
public class WorldReplacer {

    private final Logger logger;

    public WorldReplacer(Logger logger) {
        this.logger = logger;
    }

    /**
     * Replaces the world inside the server directory.
     *
     * @param serverDirectory  the backend server's root folder
     * @param extractedWorld   the detected world directory from the archive extractor
     * @param levelName        the server's level-name (from server.properties / plugin config)
     * @throws IOException on file system errors
     */
    public void replaceWorld(Path serverDirectory, Path extractedWorld, String levelName) throws IOException {
        Path targetWorld = serverDirectory.resolve(levelName);

        // Remove existing world
        if (Files.exists(targetWorld)) {
            logger.info("[WorldReplacer] Removing existing world at " + targetWorld);
            deleteRecursively(targetWorld);
        }

        // Copy extracted world into place
        logger.info("[WorldReplacer] Installing new world from " + extractedWorld + " → " + targetWorld);
        copyRecursively(extractedWorld, targetWorld);
        logger.info("[WorldReplacer] World installed successfully.");
    }

    private void deleteRecursively(Path dir) throws IOException {
        try (var stream = Files.walk(dir)) {
            stream.sorted(java.util.Comparator.reverseOrder())
                  .forEach(p -> {
                      try { Files.delete(p); }
                      catch (IOException e) {
                          logger.warning("[WorldReplacer] Could not delete " + p + ": " + e.getMessage());
                      }
                  });
        }
    }

    private void copyRecursively(Path source, Path dest) throws IOException {
        Files.createDirectories(dest);
        try (var stream = Files.walk(source)) {
            stream.forEach(src -> {
                Path rel = source.relativize(src);
                Path target = dest.resolve(rel);
                try {
                    if (Files.isDirectory(src)) {
                        Files.createDirectories(target);
                    } else {
                        Files.copy(src, target, StandardCopyOption.REPLACE_EXISTING);
                    }
                } catch (IOException e) {
                    throw new RuntimeException("Failed to copy " + src + " to " + target, e);
                }
            });
        }
    }
}
