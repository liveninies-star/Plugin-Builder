package com.launcher.paper;

import com.launcher.paper.commands.LauncherCommand;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class LobbyPlugin extends JavaPlugin implements Listener {

    private GuiConfig guiConfig;
    private GuiManager guiManager;
    private DeploymentChannel deploymentChannel;

    /**
     * Synchronized copy of version and map data owned by the Velocity plugin.
     * Updated automatically on each sync received from Velocity.
     */
    private final SyncState syncState = new SyncState();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        reloadConfig();

        guiConfig = new GuiConfig(this);
        guiConfig.load();

        String backendServer     = getConfig().getString("backend-server",     "game");
        String mainMenuTitle     = getConfig().getString("main-menu-title",    "Launcher");
        String versionMenuTitle  = getConfig().getString("version-menu-title", "Select Version");
        String mapMenuTitle      = getConfig().getString("map-menu-title",     "Select Map");
        int mainMenuRows         = getConfig().getInt("main-menu-rows",        3);
        int joinButtonSlot       = getConfig().getInt("join-button-slot",      4);
        int versionSelectorSlot  = getConfig().getInt("version-selector-slot", 2);

        // Register plugin messaging channels
        getServer().getMessenger().registerOutgoingPluginChannel(this, "launcher:main");
        getServer().getMessenger().registerOutgoingPluginChannel(this, "BungeeCord");

        // Receive SyncData responses (and automatic pushes) from the Velocity plugin.
        // Velocity sends on two occasions:
        //   1. In response to a RequestSync message Paper sends when a player joins.
        //   2. Automatically via ServerConnectedEvent after a player connects to a backend.
        getServer().getMessenger().registerIncomingPluginChannel(this, "launcher:main",
                (channel, player, message) -> {
                    try {
                        DataInputStream in = new DataInputStream(new ByteArrayInputStream(message));
                        String subchannel = in.readUTF();
                        if ("SyncData".equals(subchannel)) {
                            receiveSyncData(in);
                        }
                    } catch (IOException e) {
                        getLogger().warning("[LauncherPaper] Failed to read incoming plugin message: "
                                + e.getMessage());
                    }
                });

        deploymentChannel = new DeploymentChannel(this, "");

        guiManager = new GuiManager(
                this, guiConfig, deploymentChannel, syncState,
                backendServer, mainMenuTitle, versionMenuTitle, mapMenuTitle,
                mainMenuRows, joinButtonSlot, versionSelectorSlot
        );

        getServer().getPluginManager().registerEvents(guiManager, this);
        getServer().getPluginManager().registerEvents(this, this);

        LauncherCommand cmd = new LauncherCommand(guiConfig, syncState);
        if (getCommand("launcher") != null) {
            getCommand("launcher").setExecutor(cmd);
            getCommand("launcher").setTabCompleter(cmd);
        }

        getLogger().info("Launcher Paper plugin enabled.");
    }

    @Override
    public void onDisable() {
        getServer().getMessenger().unregisterOutgoingPluginChannel(this, "launcher:main");
        getServer().getMessenger().unregisterOutgoingPluginChannel(this, "BungeeCord");
        getServer().getMessenger().unregisterIncomingPluginChannel(this, "launcher:main");
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();

        if (!player.getInventory().contains(Material.COMPASS)) {
            ItemStack compass = new ItemStack(Material.COMPASS);
            ItemMeta meta = compass.getItemMeta();
            if (meta != null) {
                meta.setDisplayName(ChatColor.AQUA + "Launcher");
                meta.setLore(List.of(ChatColor.GRAY + "Right-click to open the map launcher"));
                compass.setItemMeta(meta);
            }
            player.getInventory().setItem(0, compass);
        }

        // Delay the sync request by 2 ticks (100 ms). This gives Velocity time to
        // finish its side of the login handshake so the plugin-message channel is
        // fully open before we send through it.
        getServer().getScheduler().runTaskLater(this, () -> {
            if (player.isOnline()) {
                sendSyncRequest(player);
            }
        }, 2L);
    }

    // ─── Sync helpers ─────────────────────────────────────────────────────────

    /**
     * Asks Velocity for the current version/map catalogue.
     * Velocity responds with a SyncData message (see {@link #receiveSyncData}).
     * Additionally, Velocity pushes SyncData automatically via ServerConnectedEvent,
     * so this call acts as a second channel rather than the sole mechanism.
     */
    private void sendSyncRequest(Player player) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeUTF("RequestSync");
            player.sendPluginMessage(this, "launcher:main", bytes.toByteArray());
        } catch (IOException e) {
            getLogger().warning("[LauncherPaper] Failed to send RequestSync: " + e.getMessage());
        }
    }

    /**
     * Parses a SyncData payload from Velocity and updates the shared SyncState.
     *
     * Wire format (subchannel string already consumed by caller):
     *   int  numVersions
     *   for each version: UTF versionId
     *   int  numMaps
     *   for each map: UTF mapId, UTF displayName, UTF description, UTF versionId
     */
    private void receiveSyncData(DataInputStream in) throws IOException {
        Set<String> versions = new LinkedHashSet<>();
        Map<String, List<MapMenu.MapInfo>> maps = new LinkedHashMap<>();

        int numVersions = in.readInt();
        for (int i = 0; i < numVersions; i++) {
            versions.add(in.readUTF());
        }

        int numMaps = in.readInt();
        for (int i = 0; i < numMaps; i++) {
            String mapId       = in.readUTF();
            String displayName = in.readUTF();
            String description = in.readUTF();
            String versionId   = in.readUTF();
            maps.computeIfAbsent(versionId, v -> new ArrayList<>())
                .add(new MapMenu.MapInfo(mapId, displayName, description));
        }

        syncState.update(versions, maps);
        getLogger().info("[LauncherPaper] Synced " + versions.size()
                + " version(s) and " + numMaps + " map(s) from Velocity.");
    }
}
