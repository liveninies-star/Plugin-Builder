package com.launcher.paper;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Manages the main lobby menu and handles all inventory click routing.
 * Opens the main menu on right-click of a compass.
 * Routes clicks through: Main Menu → Version Menu → Map Menu → Deploy.
 *
 * All version and map data is read live from SyncState, which is kept
 * up-to-date by the Velocity plugin. GuiManager never holds its own copy.
 */
public class GuiManager implements Listener {

    private final JavaPlugin plugin;
    private final GuiConfig guiConfig;
    private final DeploymentChannel deploymentChannel;
    private final SyncState syncState;
    private final String backendServer;

    // Config values
    private final String mainMenuTitle;
    private final String versionMenuTitle;
    private final String mapMenuTitle;
    private final int mainMenuRows;
    private final int joinButtonSlot;
    private final int versionSelectorSlot;

    public GuiManager(JavaPlugin plugin, GuiConfig guiConfig, DeploymentChannel deploymentChannel,
                      SyncState syncState, String backendServer,
                      String mainMenuTitle, String versionMenuTitle, String mapMenuTitle,
                      int mainMenuRows, int joinButtonSlot, int versionSelectorSlot) {
        this.plugin = plugin;
        this.guiConfig = guiConfig;
        this.deploymentChannel = deploymentChannel;
        this.syncState = syncState;
        this.backendServer = backendServer;
        this.mainMenuTitle = mainMenuTitle;
        this.versionMenuTitle = versionMenuTitle;
        this.mapMenuTitle = mapMenuTitle;
        this.mainMenuRows = mainMenuRows;
        this.joinButtonSlot = joinButtonSlot;
        this.versionSelectorSlot = versionSelectorSlot;
    }

    public void openMainMenu(Player player) {
        Inventory inv = Bukkit.createInventory(null, mainMenuRows * 9,
                ChatColor.translateAlternateColorCodes('&', mainMenuTitle));

        inv.setItem(joinButtonSlot, buildJoinButton());
        inv.setItem(versionSelectorSlot, buildVersionSelectorButton());

        player.openInventory(inv);
    }

    private ItemStack buildJoinButton() {
        ItemStack item = new ItemStack(guiConfig.getJoinMaterial());
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(ChatColor.translateAlternateColorCodes('&', guiConfig.getJoinName()));
            List<String> lore = new ArrayList<>();
            for (String line : guiConfig.getJoinLore()) {
                lore.add(ChatColor.translateAlternateColorCodes('&', line));
            }
            if (lore.isEmpty()) {
                lore.add(ChatColor.GRAY + "Connect to the currently running server");
            }
            meta.setLore(lore);
            item.setItemMeta(meta);
        }
        return item;
    }

    private ItemStack buildVersionSelectorButton() {
        ItemStack item = new ItemStack(Material.COMPASS);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(ChatColor.AQUA + "Select Version & Map");
            meta.setLore(List.of(ChatColor.GRAY + "Browse versions and deploy a map"));
            item.setItemMeta(meta);
        }
        return item;
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;

        // Only handle clicks inside the top (GUI) inventory — ignore player's own inventory
        if (event.getClickedInventory() == null
                || !event.getClickedInventory().equals(event.getView().getTopInventory())) return;

        if (event.getCurrentItem() == null || event.getCurrentItem().getType() == Material.AIR) return;

        String title = event.getView().getTitle();

        if (isMainMenu(title)) {
            event.setCancelled(true);
            handleMainMenuClick(player, event.getSlot());
            return;
        }

        // Read live from SyncState — always reflects Velocity's current catalogue
        VersionMenu versionMenu = new VersionMenu(versionMenuTitle, syncState.getVersionIds(), guiConfig);
        if (versionMenu.isVersionMenu(title)) {
            event.setCancelled(true);
            String versionId = versionMenu.getVersionAtSlot(event.getSlot());
            if (versionId != null) {
                List<MapMenu.MapInfo> maps = syncState.getMapsByVersion().getOrDefault(versionId, List.of());
                if (maps.isEmpty()) {
                    player.sendMessage(ChatColor.RED + "No maps are configured for version " + versionId + ".");
                } else {
                    new MapMenu(mapMenuTitle, versionId, maps, guiConfig).open(player);
                }
            }
            return;
        }

        MapMenu mapMenuCheck = findMapMenu(title);
        if (mapMenuCheck != null) {
            event.setCancelled(true);
            String mapId = mapMenuCheck.getMapIdAtSlot(event.getSlot());
            if (mapId != null) {
                player.closeInventory();
                player.sendMessage(ChatColor.YELLOW + "Requesting deployment...");
                deploymentChannel.sendDeployRequest(player, mapId);
            }
        }
    }

    @EventHandler
    public void onPlayerInteract(PlayerInteractEvent event) {
        Player player = event.getPlayer();
        ItemStack item = player.getInventory().getItemInMainHand();

        if (item.getType() == Material.COMPASS) {
            var action = event.getAction();
            if (action == org.bukkit.event.block.Action.RIGHT_CLICK_AIR
                    || action == org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK) {
                event.setCancelled(true);
                openMainMenu(player);
            }
        }
    }

    private void handleMainMenuClick(Player player, int slot) {
        if (slot == joinButtonSlot) {
            player.closeInventory();
            player.sendMessage(ChatColor.GRAY + "Connecting to backend server...");
            player.sendPluginMessage(plugin, "BungeeCord", buildConnectMessage(player));
        } else if (slot == versionSelectorSlot) {
            if (syncState.isEmpty()) {
                player.sendMessage(ChatColor.RED + "Version data not yet loaded. Try again in a moment.");
                return;
            }
            new VersionMenu(versionMenuTitle, syncState.getVersionIds(), guiConfig).open(player);
        }
    }

    private byte[] buildConnectMessage(Player player) {
        try {
            java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
            java.io.DataOutputStream out = new java.io.DataOutputStream(bytes);
            out.writeUTF("Connect");
            out.writeUTF(backendServer);
            return bytes.toByteArray();
        } catch (Exception e) {
            plugin.getLogger().warning("Failed to build connect message: " + e.getMessage());
            return new byte[0];
        }
    }

    private boolean isMainMenu(String title) {
        return ChatColor.stripColor(title)
                .equals(ChatColor.stripColor(
                        ChatColor.translateAlternateColorCodes('&', mainMenuTitle)));
    }

    /**
     * Searches the current SyncState for a version whose map menu title matches.
     * Always reads live from SyncState so it reflects the latest sync from Velocity.
     */
    private MapMenu findMapMenu(String inventoryTitle) {
        for (Map.Entry<String, List<MapMenu.MapInfo>> entry : syncState.getMapsByVersion().entrySet()) {
            MapMenu candidate = new MapMenu(mapMenuTitle, entry.getKey(), entry.getValue(), guiConfig);
            if (candidate.isMapMenu(inventoryTitle)) return candidate;
        }
        return null;
    }
}
