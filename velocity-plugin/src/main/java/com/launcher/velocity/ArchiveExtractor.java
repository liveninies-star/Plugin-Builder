package com.launcher.velocity;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Enumeration;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.logging.Logger;

/**
 * Extracts a Minecraft map ZIP archive and locates the actual world directory.
 *
 * Supports arbitrary nesting:
 *   Map/world/level.dat
 *   Adventure/region/level.dat
 *   Anything/Anything/level.dat
 *
 * The world is identified as the directory that directly contains level.dat.
 */
public class ArchiveExtractor {

    private final Logger logger;
    private final Path tempDirectory;

    public ArchiveExtractor(Logger logger, Path tempDirectory) {
        this.logger = logger;
        this.tempDirectory = tempDirectory;
    }

    /**
     * Extracts the ZIP and returns the path to the detected Minecraft world directory.
     * The caller must delete this directory (and its parent extraction folder) after use.
     *
     * @param zipFile path to the downloaded ZIP
     * @return path to the directory that contains level.dat (the world root)
     * @throws IOException if extraction fails or no world is found
     */
    public Path extractWorld(Path zipFile) throws IOException {
        Path extractionDir = Files.createTempDirectory(tempDirectory, "launcher-extract-");
        logger.info("[ArchiveExtractor] Extracting " + zipFile.getFileName() + " to " + extractionDir);

        try (ZipFile zip = new ZipFile(zipFile.toFile())) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                Path target = resolveEntry(extractionDir, entry.getName());
                if (entry.isDirectory()) {
                    Files.createDirectories(target);
                } else {
                    Files.createDirectories(target.getParent());
                    try (InputStream in = zip.getInputStream(entry)) {
                        Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
                    }
                }
            }
        }

        Path worldDir = findWorldDirectory(extractionDir);
        if (worldDir == null) {
            deleteRecursively(extractionDir);
            throw new IOException("No Minecraft world (level.dat) found inside the archive.");
        }

        logger.info("[ArchiveExtractor] Detected world directory: " + worldDir);
        return worldDir;
    }

    /**
     * Recursively searches for the directory that directly contains level.dat.
     */
    private Path findWorldDirectory(Path searchRoot) throws IOException {
        if (!Files.isDirectory(searchRoot)) return null;

        // Check this directory itself
        if (Files.exists(searchRoot.resolve("level.dat"))) {
            return searchRoot;
        }

        // Recurse into subdirectories
        try (var stream = Files.list(searchRoot)) {
            return stream
                    .filter(Files::isDirectory)
                    .map(sub -> {
                        try { return findWorldDirectory(sub); } catch (IOException e) { return null; }
                    })
                    .filter(p -> p != null)
                    .findFirst()
                    .orElse(null);
        }
    }

    /**
     * Safely resolves a ZIP entry name against the extraction root,
     * preventing path traversal attacks.
     */
    private Path resolveEntry(Path root, String entryName) throws IOException {
        // Normalize to forward slashes, strip leading slashes
        String normalized = entryName.replace('\\', '/');
        if (normalized.startsWith("/")) normalized = normalized.substring(1);

        Path resolved = root.resolve(normalized).normalize();
        if (!resolved.startsWith(root)) {
            throw new IOException("ZIP entry path traversal detected: " + entryName);
        }
        return resolved;
    }

    /**
     * Deletes a directory tree recursively.
     */
    public void deleteRecursively(Path dir) {
        if (dir == null || !Files.exists(dir)) return;
        try (var stream = Files.walk(dir)) {
            stream.sorted(java.util.Comparator.reverseOrder())
                  .forEach(p -> {
                      try { Files.delete(p); }
                      catch (IOException e) {
                          logger.warning("[ArchiveExtractor] Could not delete " + p + ": " + e.getMessage());
                      }
                  });
        } catch (IOException e) {
            logger.warning("[ArchiveExtractor] Failed to walk directory for deletion: " + e.getMessage());
        }
    }
}
