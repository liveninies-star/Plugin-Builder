package com.launcher.paper;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;

/**
 * Opens a menu listing all maps available for a specific Minecraft version.
 * Clicking a map triggers deployment.
 */
public class MapMenu {

    private static final int ROWS = 3;

    private final String title;
    private final String versionId;
    private final List<MapInfo> maps;
    private final GuiConfig guiConfig;

    public MapMenu(String title, String versionId, List<MapInfo> maps, GuiConfig guiConfig) {
        this.title = title;
        this.versionId = versionId;
        this.maps = maps;
        this.guiConfig = guiConfig;
    }

    public void open(Player player) {
        Inventory inv = Bukkit.createInventory(null, ROWS * 9,
                ChatColor.translateAlternateColorCodes('&', title + " - " + versionId));

        for (int i = 0; i < maps.size() && i < inv.getSize(); i++) {
            MapInfo info = maps.get(i);
            Material material = guiConfig.getMapMaterial(info.id());
            String name = guiConfig.getMapName(info.id(), info.displayName());
            List<String> lore = buildLore(info.id(), info.description());

            ItemStack item = new ItemStack(material);
            ItemMeta meta = item.getItemMeta();
            if (meta != null) {
                meta.setDisplayName(ChatColor.translateAlternateColorCodes('&', name));
                meta.setLore(lore);
                item.setItemMeta(meta);
            }
            inv.setItem(i, item);
        }

        player.openInventory(inv);
    }

    private List<String> buildLore(String mapId, String defaultDescription) {
        List<String> raw = guiConfig.getMapLore(mapId);
        List<String> result = new ArrayList<>();

        if (!raw.isEmpty()) {
            for (String line : raw) {
                result.add(ChatColor.translateAlternateColorCodes('&', line));
            }
        } else if (!defaultDescription.isBlank()) {
            result.add(ChatColor.GRAY + defaultDescription);
        }

        result.add("");
        result.add(ChatColor.YELLOW + "Click to deploy");
        return result;
    }

    /**
     * Returns the map ID for the given slot, or null if out of range.
     */
    public String getMapIdAtSlot(int slot) {
        if (slot < 0 || slot >= maps.size()) return null;
        return maps.get(slot).id();
    }

    public boolean isMapMenu(String inventoryTitle) {
        String stripped = ChatColor.stripColor(inventoryTitle);
        String expected = ChatColor.stripColor(
                ChatColor.translateAlternateColorCodes('&', title));
        return stripped.startsWith(expected);
    }

    public String getVersionId() {
        return versionId;
    }

    public record MapInfo(String id, String displayName, String description) {}
}
