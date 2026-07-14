package com.launcher.velocity;

import com.launcher.velocity.config.MapEntry;
import com.launcher.velocity.config.PluginConfig;
import com.launcher.velocity.config.VersionEntry;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Logger;

/**
 * Orchestrates the full deployment flow for a selected map.
 *
 * Deployment sequence:
 *   1. Acquire deployment lock (reject concurrent requests).
 *   2. Stop the backend (always, before any file operations).
 *   3. If the required Minecraft version is not installed, perform version installation.
 *   4. Download the map ZIP.
 *   5. Extract archive, detect world directory.
 *   6. Replace world.
 *   7. Configure resource pack.
 *   8. Start backend.
 *   9. Release deployment lock.
 *
 * The backend is stopped before version installation so that the VersionInstaller
 * can safely perform its own start/stop cycle without hitting an "already running"
 * error from a previous deployment.
 */
public class DeploymentManager {

    private final Logger logger;
    private final ProxyServer proxy;
    private final PluginConfig config;
    private final BackendController backend;
    private final VersionInstaller versionInstaller;
    private final DownloadManager downloader;
    private final ArchiveExtractor extractor;
    private final WorldReplacer worldReplacer;
    private final ResourcePackConfigurator resourcePackConfigurator;
    private final Path dataDirectory;

    private final AtomicBoolean locked = new AtomicBoolean(false);

    public DeploymentManager(Logger logger, ProxyServer proxy, PluginConfig config,
                             BackendController backend, VersionInstaller versionInstaller,
                             DownloadManager downloader, ArchiveExtractor extractor,
                             WorldReplacer worldReplacer,
                             ResourcePackConfigurator resourcePackConfigurator,
                             Path dataDirectory) {
        this.logger = logger;
        this.proxy = proxy;
        this.config = config;
        this.backend = backend;
        this.versionInstaller = versionInstaller;
        this.downloader = downloader;
        this.extractor = extractor;
        this.worldReplacer = worldReplacer;
        this.resourcePackConfigurator = resourcePackConfigurator;
        this.dataDirectory = dataDirectory;
    }

    /**
     * Begins deployment of the given map asynchronously.
     * If a deployment is already in progress the request is rejected immediately.
     */
    public CompletableFuture<Void> deploy(String mapId, UUID requester) {
        if (!locked.compareAndSet(false, true)) {
            tell(requester, NamedTextColor.RED,
                    "A deployment is already in progress. Please wait for it to finish.");
            return CompletableFuture.completedFuture(null);
        }

        MapEntry map = config.getMap(mapId);
        if (map == null) {
            locked.set(false);
            tell(requester, NamedTextColor.RED, "Unknown map: " + mapId);
            return CompletableFuture.completedFuture(null);
        }

        VersionEntry version = config.getVersion(map.getVersion());
        if (version == null) {
            locked.set(false);
            tell(requester, NamedTextColor.RED, "Unknown version: " + map.getVersion());
            return CompletableFuture.completedFuture(null);
        }

        tell(requester, NamedTextColor.YELLOW,
                "Deploying " + map.getDisplayName() + " (" + map.getVersion() + ")...");
        broadcast(NamedTextColor.YELLOW,
                "[Launcher] Deploying " + map.getDisplayName() + " on " + map.getVersion() + "...");

        return CompletableFuture
                .runAsync(() -> runDeployment(map, version, requester))
                .exceptionally(e -> {
                    logger.severe("[DeploymentManager] Unexpected error: " + e.getMessage());
                    e.printStackTrace();
                    locked.set(false);
                    return null;
                });
    }

    private void runDeployment(MapEntry map, VersionEntry version, UUID requester) {
        Path backendDir = resolveBackendDirectory();
        Path downloadedFile = null;
        Path extractedWorld = null;

        try {
            // ── Step 1: Stop the backend before any file operations ───────────
            // This must happen first so VersionInstaller can do its own start/stop
            // without hitting an "already running" error.
            tell(requester, NamedTextColor.GRAY, "Stopping backend server...");
            backend.stop();

            // ── Step 2: Version installation (if needed) ──────────────────────
            if (!versionInstaller.isInstalled(version.getId())) {
                String current = versionInstaller.getInstalledVersion();
                if (current != null) {
                    tell(requester, NamedTextColor.GRAY,
                            "Switching from Minecraft " + current + " to " + version.getId() + "...");
                } else {
                    tell(requester, NamedTextColor.GRAY,
                            "Installing Minecraft " + version.getId() + " (first time)...");
                }
                broadcast(NamedTextColor.YELLOW,
                        "[Launcher] Installing Minecraft " + version.getId() + "...");

                versionInstaller.install(
                        version, backendDir,
                        config.getBackendPort(), config.isOnlineMode(), config.getLevelName(),
                        config.getReadinessPattern(), config.getStartupTimeoutSeconds(),
                        config.getBackendJvmArgs());

                tell(requester, NamedTextColor.GRAY, "Version installed.");
            } else {
                tell(requester, NamedTextColor.GRAY,
                        "Minecraft " + version.getId() + " is already installed.");
            }

            // ── Step 3: Download the map ZIP ──────────────────────────────────
            tell(requester, NamedTextColor.GRAY, "Downloading " + map.getDisplayName() + "...");
            downloadedFile = downloader.download(map.getDownloadUrl());

            // ── Step 4: Extract archive, detect world ─────────────────────────
            tell(requester, NamedTextColor.GRAY, "Extracting archive...");
            extractedWorld = extractor.extractWorld(downloadedFile);

            // ── Step 5: Replace world ─────────────────────────────────────────
            tell(requester, NamedTextColor.GRAY, "Installing world...");
            worldReplacer.replaceWorld(backendDir, extractedWorld, config.getLevelName());

            // ── Step 6: Configure resource pack ──────────────────────────────
            tell(requester, NamedTextColor.GRAY, "Configuring resource pack...");
            resourcePackConfigurator.configure(backendDir, map.getResourcePackUrl());

            // ── Step 7: Start the backend ─────────────────────────────────────
            tell(requester, NamedTextColor.GRAY, "Starting backend server...");
            Path serverJar = backendDir.resolve("server.jar");
            backend.start(
                    backendDir, version.getId(),
                    buildCommand(config.getBackendJvmArgs(), serverJar),
                    config.getReadinessPattern(), config.getStartupTimeoutSeconds());

            // ── Done ──────────────────────────────────────────────────────────
            tell(requester, NamedTextColor.GREEN,
                    "Deployment complete! Use the join button in the lobby to connect.");
            broadcast(NamedTextColor.GREEN,
                    "[Launcher] " + map.getDisplayName() + " is ready. Use the join button to connect.");

        } catch (Exception e) {
            logger.severe("[DeploymentManager] Deployment failed: " + e.getMessage());
            e.printStackTrace();
            tell(requester, NamedTextColor.RED, "Deployment failed: " + e.getMessage());
            broadcast(NamedTextColor.RED,
                    "[Launcher] Deployment of " + map.getDisplayName() + " failed.");
        } finally {
            // Always clean temp files and release the lock
            if (extractedWorld != null) {
                extractor.deleteRecursively(extractedWorld.getParent());
            }
            if (downloadedFile != null) {
                downloader.deleteSilently(downloadedFile);
            }
            locked.set(false);
        }
    }

    /**
     * Resolves the backend directory path from config.
     * Absolute paths are used as-is; relative paths are resolved against the
     * Velocity working directory (the proxy root), not the plugin data directory.
     */
    public Path resolveBackendDirectory() {
        Path dir = Path.of(config.getBackendDirectory());
        if (dir.isAbsolute()) return dir;
        return Path.of("").toAbsolutePath().resolve(dir);
    }

    public boolean isDeploying() {
        return locked.get();
    }

    private void tell(UUID playerId, NamedTextColor color, String message) {
        if (playerId == null) return;
        proxy.getPlayer(playerId).ifPresent(p ->
                p.sendMessage(Component.text(message, color)));
    }

    private void broadcast(NamedTextColor color, String message) {
        for (Player p : proxy.getAllPlayers()) {
            p.sendMessage(Component.text(message, color));
        }
    }
}
