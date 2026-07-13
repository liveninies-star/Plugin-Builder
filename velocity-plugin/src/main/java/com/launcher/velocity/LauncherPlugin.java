package com.launcher.velocity;

import com.google.inject.Inject;
import com.launcher.velocity.config.PluginConfig;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.PluginMessageEvent;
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
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.util.UUID;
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

        // Detect any version already installed from a previous run so that a proxy
        // restart does not force a full reinstall before the next deployment.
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

    @Subscribe
    public void onPluginMessage(PluginMessageEvent event) {
        if (!event.getIdentifier().equals(CHANNEL)) return;
        if (!(event.getSource() instanceof ServerConnection)) return;

        event.setResult(PluginMessageEvent.ForwardResult.handled());

        // Guard: if initialization failed (e.g. config load error) ignore all messages
        if (deploymentManager == null || versionInstaller == null) {
            logger.warning("[LauncherPlugin] Plugin not fully initialized — ignoring plugin message.");
            return;
        }

        try {
            DataInputStream in = new DataInputStream(
                    new ByteArrayInputStream(event.getData()));
            String subchannel = in.readUTF();

            switch (subchannel) {
                case "Deploy" -> handleDeploy(in);
                case "Status"  -> handleStatus(in);
                default -> logger.warning("Unknown subchannel from Paper: " + subchannel);
            }
        } catch (Exception e) {
            // Catches both IOException and unexpected runtime exceptions (e.g. malformed UUID)
            logger.warning("Failed to handle plugin message: " + e.getMessage());
        }
    }

    private void handleDeploy(DataInputStream in) throws IOException {
        String mapId = in.readUTF();
        String playerUuidStr = in.readUTF();
        UUID playerUuid = UUID.fromString(playerUuidStr);
        logger.info("Deploy request for map '" + mapId + "' from " + playerUuid);
        deploymentManager.deploy(mapId, playerUuid);
    }

    private void handleStatus(DataInputStream in) throws IOException {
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
}
