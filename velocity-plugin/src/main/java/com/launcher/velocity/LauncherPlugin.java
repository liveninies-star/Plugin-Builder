package com.launcher.velocity;

import com.google.inject.Inject;
import com.launcher.velocity.config.MapEntry;
import com.launcher.velocity.config.PluginConfig;
import com.launcher.velocity.config.VersionEntry;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.PluginMessageEvent;
import com.velocitypowered.api.event.player.ServerConnectedEvent;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.event.proxy.ProxyShutdownEvent;
import com.velocitypowered.api.proxy.messages.LegacyChannelIdentifier;
import com.velocitypowered.api.plugin.Plugin;
import com.velocitypowered.api.plugin.annotation.DataDirectory;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.ServerConnection;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Collection;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

@Plugin(
    id = "launcher-velocity",
    name = "Launcher Velocity",
    version = "1.0.0",
    description = "Backend server management and deployment",
    authors = {"launcher"}
)
public class LauncherPlugin {

    static final LegacyChannelIdentifier CHANNEL = new LegacyChannelIdentifier("launcher:main");

    private final ProxyServer proxy;
    private final Logger logger;
    private final Path dataDirectory;

    private PluginConfig config;
    private BackendController backendController;
    private VersionInstaller versionInstaller;
    private DeploymentManager deploymentManager;

    @Inject
    public LauncherPlugin(ProxyServer proxy, Logger logger, @DataDirectory Path dataDirectory) {
        this.proxy = proxy;
        this.logger = logger;
        this.dataDirectory = dataDirectory;
    }

    @Subscribe
    public void onProxyInit(ProxyInitializeEvent event) {
        try {
            config = new PluginConfig(logger, dataDirectory);
            config.load();
        } catch (IOException e) {
            logger.severe("Failed to load configuration: " + e.getMessage());
            return;
        }

        Path tempDir = dataDirectory.resolve("temp");

        backendController = new BackendController(logger);

        DownloadManager downloader = new DownloadManager(logger, tempDir);
        ArchiveExtractor extractor = new ArchiveExtractor(logger, tempDir);
        WorldReplacer worldReplacer = new WorldReplacer(logger);
        ResourcePackConfigurator resourcePackConfigurator = new ResourcePackConfigurator(logger);

        versionInstaller = new VersionInstaller(logger, downloader, backendController);

        deploymentManager = new DeploymentManager(
                logger, proxy, config,
                backendController, versionInstaller,
                downloader, extractor,
                worldReplacer, resourcePackConfigurator,
                dataDirectory
        );

        versionInstaller.detectInstalledVersion(deploymentManager.resolveBackendDirectory());

        proxy.getChannelRegistrar().register(CHANNEL);
        logger.info("Launcher Velocity plugin enabled.");
    }

    @Subscribe
    public void onProxyShutdown(ProxyShutdownEvent event) {
        if (backendController != null && backendController.isRunning()) {
            logger.info("Proxy shutting down — stopping backend server...");
            try {
                backendController.stop();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /**
     * Automatically push SyncData to a backend server after a player connects.
     *
     * This fires AFTER the login sequence between Velocity and the backend is
     * complete, so plugin-message channels are fully negotiated. A short delay
     * is added to let the backend finish its own join processing.
     */
    @Subscribe
    public void onServerConnected(ServerConnectedEvent event) {
        if (config == null) return;
        proxy.getScheduler()
                .buildTask(this, () -> {
                    event.getPlayer().getCurrentServer().ifPresent(conn -> {
                        try {
                            byte[] payload = buildSyncPayload();
                            boolean sent = conn.sendPluginMessage(CHANNEL, payload);
                            logger.fine("[LauncherPlugin] SyncData pushed to "
                                    + conn.getServerInfo().getName() + " (delivered=" + sent + ")");
                        } catch (IOException e) {
                            logger.warning("[LauncherPlugin] SyncData push failed: " + e.getMessage());
                        }
                    });
                })
                .delay(500L, TimeUnit.MILLISECONDS)
                .schedule();
    }

    @Subscribe
    public void onPluginMessage(PluginMessageEvent event) {
        if (!event.getIdentifier().equals(CHANNEL)) return;
        if (!(event.getSource() instanceof ServerConnection source)) return;

        event.setResult(PluginMessageEvent.ForwardResult.handled());

        if (config == null) {
            logger.warning("[LauncherPlugin] Plugin not fully initialized — ignoring plugin message.");
            return;
        }

        try {
            DataInputStream in = new DataInputStream(
                    new ByteArrayInputStream(event.getData()));
            String subchannel = in.readUTF();

            switch (subchannel) {
                case "Deploy"      -> handleDeploy(in);
                case "Status"      -> handleStatus(in);
                case "RequestSync" -> handleRequestSync(source);
                default -> logger.warning("Unknown subchannel from Paper: " + subchannel);
            }
        } catch (Exception e) {
            logger.warning("Failed to handle plugin message: " + e.getMessage());
        }
    }

    // ─── Message handlers ────────────────────────────────────────────────────

    private void handleDeploy(DataInputStream in) throws IOException {
        if (deploymentManager == null || versionInstaller == null) {
            logger.warning("[LauncherPlugin] Deploy received but plugin not fully initialized.");
            return;
        }
        String mapId = in.readUTF();
        String playerUuidStr = in.readUTF();
        UUID playerUuid = UUID.fromString(playerUuidStr);
        logger.info("Deploy request for map '" + mapId + "' from " + playerUuid);
        deploymentManager.deploy(mapId, playerUuid);
    }

    private void handleStatus(DataInputStream in) throws IOException {
        if (deploymentManager == null || versionInstaller == null) {
            logger.warning("[LauncherPlugin] Status received but plugin not fully initialized.");
            return;
        }
        String playerUuidStr = in.readUTF();
        UUID playerUuid = UUID.fromString(playerUuidStr);

        boolean running = backendController.isRunning();
        boolean deploying = deploymentManager.isDeploying();
        String activeVersion = backendController.getActiveVersion();
        String installedVersion = versionInstaller.getInstalledVersion();

        proxy.getPlayer(playerUuid).ifPresent(p -> {
            if (deploying) {
                p.sendMessage(Component.text(
                        "A deployment is currently in progress.", NamedTextColor.YELLOW));
            } else if (running) {
                p.sendMessage(Component.text(
                        "Backend running: Minecraft " + activeVersion, NamedTextColor.GREEN));
            } else if (installedVersion != null) {
                p.sendMessage(Component.text(
                        "Backend stopped. Installed: Minecraft " + installedVersion,
                        NamedTextColor.GRAY));
            } else {
                p.sendMessage(Component.text(
                        "No backend server installed.", NamedTextColor.RED));
            }
        });
    }

    /**
     * Responds to a RequestSync from Paper with the full version/map catalogue.
     *
     * The response is scheduled with a short delay rather than being sent
     * inline in the PluginMessageEvent handler. Sending inline can silently
     * fail because Velocity may not flush the outbound packet until after the
     * current event processing pipeline completes.
     */
    private void handleRequestSync(ServerConnection source) {
        proxy.getScheduler()
                .buildTask(this, () -> {
                    try {
                        byte[] payload = buildSyncPayload();
                        boolean sent = source.sendPluginMessage(CHANNEL, payload);
                        logger.fine("[LauncherPlugin] SyncData response sent=" + sent
                                + " to " + source.getServerInfo().getName());
                    } catch (IOException e) {
                        logger.warning("[LauncherPlugin] SyncData response failed: " + e.getMessage());
                    }
                })
                .delay(200L, TimeUnit.MILLISECONDS)
                .schedule();
    }

    /**
     * Serialises the full version and map catalogue into a SyncData plugin message.
     *
     * Wire format:
     *   UTF  "SyncData"
     *   int  numVersions
     *   for each version: UTF versionId
     *   int  numMaps
     *   for each map: UTF mapId, UTF displayName, UTF description, UTF versionId
     *
     * Download URLs and resource pack URLs are excluded — those are Velocity-only.
     */
    private byte[] buildSyncPayload() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);

        out.writeUTF("SyncData");

        Collection<VersionEntry> versions = config.getVersions().values();
        out.writeInt(versions.size());
        for (VersionEntry v : versions) {
            out.writeUTF(v.getId());
        }

        Collection<MapEntry> maps = config.getMaps().values();
        out.writeInt(maps.size());
        for (MapEntry m : maps) {
            out.writeUTF(m.getId());
            out.writeUTF(m.getDisplayName());
            out.writeUTF(m.getDescription());
            out.writeUTF(m.getVersion());
        }

        return bytes.toByteArray();
    }
}
