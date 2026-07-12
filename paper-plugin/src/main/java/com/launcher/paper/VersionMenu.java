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
import java.util.Set;

/**
 * Opens a menu listing all configured Minecraft versions.
 * Clicking a version opens the map menu for that version.
 */
public class VersionMenu {

    private static final int ROWS = 3;
    private final String title;
    private final Set<String> versionIds;
    private final GuiConfig guiConfig;

    public VersionMenu(String title, Set<String> versionIds, GuiConfig guiConfig) {
        this.title = title;
        this.versionIds = versionIds;
        this.guiConfig = guiConfig;
    }

    public void open(Player player) {
        Inventory inv = Bukkit.createInventory(null, ROWS * 9,
                ChatColor.translateAlternateColorCodes('&', title));

        int slot = 0;
        for (String versionId : versionIds) {
            if (slot >= inv.getSize()) break;

            Material material = guiConfig.getVersionMaterial(versionId);
            String name = guiConfig.getVersionName(versionId, versionId);
            List<String> lore = translateLore(guiConfig.getVersionLore(versionId));

            ItemStack item = new ItemStack(material);
            ItemMeta meta = item.getItemMeta();
            if (meta != null) {
                meta.setDisplayName(ChatColor.translateAlternateColorCodes('&', name));
                meta.setLore(lore);
                item.setItemMeta(meta);
            }

            inv.setItem(slot++, item);
        }

        player.openInventory(inv);
    }

    private List<String> translateLore(List<String> raw) {
        List<String> translated = new ArrayList<>();
        for (String line : raw) {
            translated.add(ChatColor.translateAlternateColorCodes('&', line));
        }
        return translated;
    }

    /**
     * Returns the version ID for the clicked slot, or null if no version is there.
     */
    public String getVersionAtSlot(int slot) {
        int i = 0;
        for (String versionId : versionIds) {
            if (i == slot) return versionId;
            i++;
        }
        return null;
    }

    public boolean isVersionMenu(String inventoryTitle) {
        return ChatColor.stripColor(inventoryTitle)
                .equals(ChatColor.stripColor(
                        ChatColor.translateAlternateColorCodes('&', title)));
    }
}
