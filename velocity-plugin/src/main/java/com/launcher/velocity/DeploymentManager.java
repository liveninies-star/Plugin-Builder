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
 * Holds the deployment lock; all steps except process management are done here.
 */
public class DeploymentManager {

    private final Logger logger;
    private final ProxyServer proxy;
    private final PluginConfig config;
    private final BackendController backend;
    private final DownloadManager downloader;
    private final ArchiveExtractor extractor;
    private final WorldReplacer worldReplacer;
    private final ResourcePackConfigurator resourcePackConfigurator;
    private final Path dataDirectory;

    private final AtomicBoolean locked = new AtomicBoolean(false);

    public DeploymentManager(Logger logger, ProxyServer proxy, PluginConfig config,
                             BackendController backend, DownloadManager downloader,
                             ArchiveExtractor extractor, WorldReplacer worldReplacer,
                             ResourcePackConfigurator resourcePackConfigurator,
                             Path dataDirectory) {
        this.logger = logger;
        this.proxy = proxy;
        this.config = config;
        this.backend = backend;
        this.downloader = downloader;
        this.extractor = extractor;
        this.worldReplacer = worldReplacer;
        this.resourcePackConfigurator = resourcePackConfigurator;
        this.dataDirectory = dataDirectory;
    }

    /**
     * Begins deployment of the given map asynchronously.
     * If a deployment is already in progress the request is rejected immediately.
     *
     * @param mapId     the map identifier from maps.yml
     * @param requester UUID of the player who triggered the deployment (for feedback)
     * @return CompletableFuture that completes when deployment finishes or fails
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
        Path serverDir = resolveServerDirectory(version);
        Path downloadedZip = null;
        Path extractedWorld = null;

        try {
            // 1. Stop the current backend
            tell(requester, NamedTextColor.GRAY, "Stopping current backend...");
            backend.stop();

            // 2. Download the map ZIP
            tell(requester, NamedTextColor.GRAY, "Downloading " + map.getDisplayName() + "...");
            downloadedZip = downloader.download(map.getDownloadUrl());

            // 3. Extract archive and locate world
            tell(requester, NamedTextColor.GRAY, "Extracting archive...");
            extractedWorld = extractor.extractWorld(downloadedZip);

            // 4. Replace the world
            tell(requester, NamedTextColor.GRAY, "Installing world...");
            worldReplacer.replaceWorld(serverDir, extractedWorld);

            // 5. Configure resource pack
            tell(requester, NamedTextColor.GRAY, "Configuring resource pack...");
            resourcePackConfigurator.configure(serverDir, map.getResourcePackUrl());

            // 6. Start the backend
            tell(requester, NamedTextColor.GRAY, "Starting backend server...");
            String[] cmd = buildStartCommand(serverDir);
            backend.start(serverDir, version.getId(), cmd);

            // Done
            tell(requester, NamedTextColor.GREEN,
                    "Deployment complete! Use the join button to connect.");
            broadcast(NamedTextColor.GREEN,
                    "[Launcher] " + map.getDisplayName() + " is ready! Use the lobby join button to connect.");

        } catch (Exception e) {
            logger.severe("[DeploymentManager] Deployment failed: " + e.getMessage());
            e.printStackTrace();
            tell(requester, NamedTextColor.RED, "Deployment failed: " + e.getMessage());
            broadcast(NamedTextColor.RED, "[Launcher] Deployment of " + map.getDisplayName() + " failed.");
        } finally {
            // Clean up temp files regardless of outcome
            if (extractedWorld != null) {
                extractor.deleteRecursively(extractedWorld.getParent());
            }
            if (downloadedZip != null) {
                downloader.deleteSilently(downloadedZip);
            }
            locked.set(false);
        }
    }

    /**
     * Builds the start command array from the server.jar in the server directory.
     * Looks for 'start.sh' first; falls back to running a jar named 'server.jar'.
     */
    private String[] buildStartCommand(Path serverDir) {
        // Prefer a start script if one exists
        Path startScript = serverDir.resolve("start.sh");
        if (startScript.toFile().exists()) {
            return new String[]{"bash", startScript.toAbsolutePath().toString()};
        }
        // Default: java -jar server.jar nogui
        return new String[]{"java", "-jar", serverDir.resolve("server.jar").toAbsolutePath().toString(), "nogui"};
    }

    private Path resolveServerDirectory(VersionEntry version) {
        Path dir = Path.of(version.getDirectory());
        if (dir.isAbsolute()) return dir;
        // Relative to plugin data directory's parent (the proxy root)
        return dataDirectory.getParent().resolve(dir);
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
