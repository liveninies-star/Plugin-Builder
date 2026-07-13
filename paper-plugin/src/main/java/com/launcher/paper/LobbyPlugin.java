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
     * Updated automatically every time a player joins the lobby.
     */
    private final SyncState syncState = new SyncState();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        reloadConfig();

        guiConfig = new GuiConfig(this);
        guiConfig.load();

        String backendServer  = getConfig().getString("backend-server",  "game");
        String mainMenuTitle  = getConfig().getString("main-menu-title",  "Launcher");
        String versionMenuTitle = getConfig().getString("version-menu-title", "Select Version");
        String mapMenuTitle   = getConfig().getString("map-menu-title",   "Select Map");
        int mainMenuRows      = getConfig().getInt("main-menu-rows",      3);
        int joinButtonSlot    = getConfig().getInt("join-button-slot",    4);
        int versionSelectorSlot = getConfig().getInt("version-selector-slot", 2);

        // Register the plugin messaging channels
        getServer().getMessenger().registerOutgoingPluginChannel(this, "launcher:main");
        getServer().getMessenger().registerOutgoingPluginChannel(this, "BungeeCord");

        // Receive SyncData responses from the Velocity plugin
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

    /**
     * Gives the player a compass and requests a fresh sync from the Velocity
     * plugin. The sync response updates the GUI and command data automatically.
     */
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

        // Ask Velocity for the latest version/map catalogue.
        // The response arrives as a SyncData message and updates syncState.
        sendSyncRequest(player);
    }

    // ─── Sync helpers ─────────────────────────────────────────────────────────

    /**
     * Sends a RequestSync plugin message to the Velocity plugin, using the
     * given player as the message carrier (required by the plugin messaging API).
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
     * Wire format (after the "SyncData" subchannel string has already been read):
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
            String mapId      = in.readUTF();
            String displayName = in.readUTF();
            String description = in.readUTF();
            String versionId  = in.readUTF();
            maps.computeIfAbsent(versionId, v -> new ArrayList<>())
                .add(new MapMenu.MapInfo(mapId, displayName, description));
        }

        syncState.update(versions, maps);
        getLogger().info("[LauncherPaper] Synced " + versions.size()
                + " version(s) and " + numMaps + " map(s) from Velocity.");
    }
}
