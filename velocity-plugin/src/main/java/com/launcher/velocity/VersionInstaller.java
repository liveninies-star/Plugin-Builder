package com.launcher.velocity;

import com.launcher.velocity.config.VersionEntry;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Logger;

/**
 * Installs a Minecraft version into the backend directory.
 *
 * Flow:
 *   1. Prepare a fresh temp directory.
 *   2. Download the Vanilla server JAR → "server.jar".
 *   3. Write "eula.txt" with eula=true.
 *   4. Start the server once so Minecraft generates its required files.
 *   5. Wait until the server signals it has finished initializing.
 *   6. Stop the server cleanly.
 *   7. Apply universal backend configuration (server.properties).
 *   8. Safely replace the old backend directory:
 *        a. Rename old backend → backend-backup (preserves it)
 *        b. Rename temp → backend
 *        c. If (b) fails, restore backup; if (b) succeeds, delete backup
 *   9. Record the installed version both in memory and on disk.
 *
 * The existing backend is never deleted until the new installation is confirmed
 * to be in place. If anything fails the temp directory is cleaned and the
 * existing backend (if present) is restored untouched.
 */
public class VersionInstaller {

    /** Written inside the backend directory so the installed version survives proxy restarts. */
    private static final String VERSION_FILE = ".launcher-version";

    private final Logger logger;
    private final DownloadManager downloader;
    private final BackendController backend;

    private final AtomicReference<String> installedVersion = new AtomicReference<>(null);

    public VersionInstaller(Logger logger, DownloadManager downloader, BackendController backend) {
        this.logger = logger;
        this.downloader = downloader;
        this.backend = backend;
    }

    /**
     * Returns true if the given version is already installed (and usable).
     */
    public boolean isInstalled(String versionId) {
        return versionId.equals(installedVersion.get());
    }

    public String getInstalledVersion() {
        return installedVersion.get();
    }

    /**
     * Reads the installed version from disk if a backend directory already exists.
     * Call this once on startup so a proxy restart does not force a full reinstall.
     *
     * @param backendDir the permanent backend directory
     */
    public void detectInstalledVersion(Path backendDir) {
        Path versionFile = backendDir.resolve(VERSION_FILE);
        if (!Files.exists(versionFile)) return;
        try {
            String v = Files.readString(versionFile, StandardCharsets.UTF_8).trim();
            if (!v.isBlank()) {
                installedVersion.set(v);
                logger.info("[VersionInstaller] Detected installed version from disk: " + v);
            }
        } catch (IOException e) {
            logger.warning("[VersionInstaller] Could not read " + VERSION_FILE + ": " + e.getMessage());
        }
    }

    /**
     * Installs the given Minecraft version.
     *
     * @param version              the version to install
     * @param backendDir           the permanent backend directory (will be replaced safely)
     * @param backendPort          port for the backend server
     * @param onlineMode           whether online-mode should be enabled
     * @param levelName            the world/level-name
     * @param readinessPattern     substring to match in server stdout to detect readiness
     * @param startupTimeoutSeconds seconds to wait for readiness before giving up
     * @param jvmArgs              extra JVM flags to prepend (e.g. "-Dio.netty.noUnsafe=true")
     * @throws Exception on any installation failure
     */
    public void install(VersionEntry version, Path backendDir,
                        int backendPort, boolean onlineMode, String levelName,
                        String readinessPattern, long startupTimeoutSeconds,
                        String jvmArgs) throws Exception {

        Path tempDir = backendDir.getParent().resolve("backend-install-" + version.getId());
        logger.info("[VersionInstaller] Installing Minecraft " + version.getId()
                + " into temp directory " + tempDir);

        try {
            // 1. Clean slate temp directory
            if (Files.exists(tempDir)) {
                deleteRecursively(tempDir);
            }
            Files.createDirectories(tempDir);

            // 2. Download Vanilla server JAR
            logger.info("[VersionInstaller] Downloading server JAR...");
            Path downloadedJar = downloader.download(version.getDownloadUrl());
            Path serverJar = tempDir.resolve("server.jar");
            Files.move(downloadedJar, serverJar, StandardCopyOption.REPLACE_EXISTING);

            // 3. Write eula.txt
            Files.writeString(tempDir.resolve("eula.txt"), "eula=true\n", StandardCharsets.UTF_8);

            // 4. First start — let Minecraft generate its files
            logger.info("[VersionInstaller] Running first-time server initialization for " + version.getId() + "...");
            backend.start(tempDir, version.getId(),
                    buildCommand(jvmArgs, serverJar),
                    readinessPattern, startupTimeoutSeconds);

            // 5. Stop cleanly
            logger.info("[VersionInstaller] Initialization complete. Stopping server...");
            backend.stop();

            // 6. Apply universal backend configuration
            applyUniversalConfig(tempDir, backendPort, onlineMode, levelName);

            // 7. Write the version marker into the temp dir before swapping it into place
            Files.writeString(tempDir.resolve(VERSION_FILE), version.getId(), StandardCharsets.UTF_8);

            // 8. Safe directory replacement:
            //    a. Rename old backend → backup (preserves it if the move below fails)
            //    b. Rename temp → backend
            //    c. On success delete backup; on failure restore backup
            logger.info("[VersionInstaller] Replacing backend directory...");
            Path backupDir = backendDir.getParent().resolve("backend-backup");
            boolean hadOld = Files.exists(backendDir);

            if (hadOld) {
                if (Files.exists(backupDir)) deleteRecursively(backupDir);
                Files.move(backendDir, backupDir);   // rename only — always same filesystem
            }

            try {
                Files.move(tempDir, backendDir);
            } catch (Exception moveEx) {
                // Restore the old backend before re-throwing
                if (hadOld && Files.exists(backupDir)) {
                    try {
                        Files.move(backupDir, backendDir);
                        logger.info("[VersionInstaller] Old backend restored after failed swap.");
                    } catch (Exception restoreEx) {
                        logger.severe("[VersionInstaller] CRITICAL: could not restore backup after failed move: "
                                + restoreEx.getMessage());
                    }
                }
                throw moveEx;
            }

            // Move succeeded — clean up the backup
            if (hadOld && Files.exists(backupDir)) {
                try { deleteRecursively(backupDir); }
                catch (Exception e) { logger.warning("[VersionInstaller] Could not remove backup dir: " + e.getMessage()); }
            }

            installedVersion.set(version.getId());
            logger.info("[VersionInstaller] Minecraft " + version.getId() + " installed successfully.");

        } catch (Exception e) {
            // Clean up temp on failure; existing backend was preserved (or restored) above
            logger.severe("[VersionInstaller] Installation failed: " + e.getMessage());
            try {
                if (Files.exists(tempDir)) deleteRecursively(tempDir);
            } catch (Exception cleanup) {
                logger.warning("[VersionInstaller] Could not clean temp dir: " + cleanup.getMessage());
            }
            throw e;
        }
    }

    /**
     * Writes the universal backend configuration to server.properties.
     * Only configures settings that exist across all supported Minecraft versions.
     * Does not touch version-specific options or resource pack settings
     * (those are set during map deployment).
     */
    private void applyUniversalConfig(Path serverDir, int port, boolean onlineMode, String levelName)
            throws IOException {

        Path propsFile = serverDir.resolve("server.properties");
        Properties props = new Properties();

        // Load existing properties if the server generated them
        if (Files.exists(propsFile)) {
            try (var in = Files.newInputStream(propsFile)) {
                props.load(in);
            }
        }

        // Apply universal settings only
        props.setProperty("server-ip", "127.0.0.1");
        props.setProperty("server-port", String.valueOf(port));
        props.setProperty("online-mode", String.valueOf(onlineMode));
        props.setProperty("level-name", levelName);

        // Write back (preserves all other properties the server generated)
        try (var out = Files.newOutputStream(propsFile)) {
            props.store(out, "Managed by launcher-velocity — do not edit server-ip, server-port, online-mode, level-name");
        }

        logger.info("[VersionInstaller] Universal config applied: port=" + port
                + " online-mode=" + onlineMode + " level=" + levelName);
    }

    /**
     * Builds the Java command array, inserting any extra JVM flags between "java" and "-jar".
     */
    private String[] buildCommand(String jvmArgs, Path serverJar) {
        List<String> cmd = new ArrayList<>();
        cmd.add("java");
        if (jvmArgs != null && !jvmArgs.isBlank()) {
            Arrays.stream(jvmArgs.trim().split("\\s+"))
                  .filter(s -> !s.isBlank())
                  .forEach(cmd::add);
        }
        cmd.add("-jar");
        cmd.add(serverJar.toAbsolutePath().toString());
        cmd.add("nogui");
        return cmd.toArray(new String[0]);
    }

    private void deleteRecursively(Path dir) throws IOException {
        try (var stream = Files.walk(dir)) {
            stream.sorted(java.util.Comparator.reverseOrder())
                  .forEach(p -> {
                      try { Files.delete(p); }
                      catch (IOException e) {
                          logger.warning("[VersionInstaller] Could not delete " + p + ": " + e.getMessage());
                      }
                  });
        }
    }
}
