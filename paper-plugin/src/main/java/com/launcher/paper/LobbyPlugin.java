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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class LobbyPlugin extends JavaPlugin implements Listener {

    private GuiConfig guiConfig;
    private GuiManager guiManager;
    private DeploymentChannel deploymentChannel;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        reloadConfig();

        guiConfig = new GuiConfig(this);
        guiConfig.load();

        String velocityServer = getConfig().getString("velocity-server", "lobby");
        String backendServer = getConfig().getString("backend-server", "game");
        String mainMenuTitle = getConfig().getString("main-menu-title", "Launcher");
        String versionMenuTitle = getConfig().getString("version-menu-title", "Select Version");
        String mapMenuTitle = getConfig().getString("map-menu-title", "Select Map");
        int mainMenuRows = getConfig().getInt("main-menu-rows", 3);
        int joinButtonSlot = getConfig().getInt("join-button-slot", 4);
        int versionSelectorSlot = getConfig().getInt("version-selector-slot", 2);

        // Register the plugin messaging channel
        getServer().getMessenger().registerOutgoingPluginChannel(this, "launcher:main");
        getServer().getMessenger().registerOutgoingPluginChannel(this, "BungeeCord");

        deploymentChannel = new DeploymentChannel(this, velocityServer);

        // Load version and map data from the Velocity plugin's config files
        // (mirrored here for GUI display — actual deployment data lives in Velocity)
        Map<String, List<MapMenu.MapInfo>> mapsByVersion = loadMapsFromConfig();
        Set<String> versionIds = mapsByVersion.keySet();

        guiManager = new GuiManager(
                this, guiConfig, deploymentChannel,
                backendServer, mainMenuTitle, versionMenuTitle, mapMenuTitle,
                mainMenuRows, joinButtonSlot, versionSelectorSlot,
                versionIds, mapsByVersion
        );

        getServer().getPluginManager().registerEvents(guiManager, this);
        getServer().getPluginManager().registerEvents(this, this);

        LauncherCommand cmd = new LauncherCommand(guiConfig, loadMapIds(), versionIds);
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
    }

    /**
     * Gives new players a compass to open the launcher menu.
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
    }

    /**
     * Loads version → map associations from the Paper config.yml.
     * To avoid duplicating maps.yml entirely, this reads from the Paper config.
     * Add your maps under the 'maps' section in Paper's config.yml.
     */
    private Map<String, List<MapMenu.MapInfo>> loadMapsFromConfig() {
        Map<String, List<MapMenu.MapInfo>> result = new LinkedHashMap<>();

        var mapsSection = getConfig().getConfigurationSection("maps");
        if (mapsSection == null) return result;

        for (String mapId : mapsSection.getKeys(false)) {
            var section = mapsSection.getConfigurationSection(mapId);
            if (section == null) continue;
            String displayName = section.getString("displayName", mapId);
            String description = section.getString("description", "");
            String version = section.getString("version", "");
            if (version.isBlank()) continue;
            result.computeIfAbsent(version, v -> new ArrayList<>())
                    .add(new MapMenu.MapInfo(mapId, displayName, description));
        }

        return result;
    }

    private Set<String> loadMapIds() {
        var mapsSection = getConfig().getConfigurationSection("maps");
        if (mapsSection == null) return Set.of();
        return mapsSection.getKeys(false);
    }
}
