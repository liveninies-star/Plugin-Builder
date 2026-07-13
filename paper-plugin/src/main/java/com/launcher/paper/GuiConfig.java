package com.launcher.paper;

import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Stores per-item display configuration (material, name, lore) for every
 * map and version slot shown in the GUI. Saved to gui-items.yml.
 */
public class GuiConfig {

    private static final String FILE_NAME = "gui-items.yml";

    private final JavaPlugin plugin;
    private File file;
    private FileConfiguration storage;

    public GuiConfig(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    public void load() {
        file = new File(plugin.getDataFolder(), FILE_NAME);
        if (!file.exists()) {
            file.getParentFile().mkdirs();
            try {
                plugin.saveResource(FILE_NAME, false);
            } catch (Exception e) {
                // saveResource throws if the resource is not embedded in the JAR;
                // fall back to creating an empty file so the plugin still starts.
                plugin.getLogger().warning(
                        "Could not save default " + FILE_NAME + " from JAR: " + e.getMessage()
                        + " — creating empty file.");
                try {
                    file.createNewFile();
                } catch (Exception ignored) {}
            }
        }
        storage = YamlConfiguration.loadConfiguration(file);
    }

    public void save() {
        try {
            storage.save(file);
        } catch (Exception e) {
            plugin.getLogger().warning("Could not save gui-items.yml: " + e.getMessage());
        }
    }

    // ─── Map items ───────────────────────────────────────────────────────────

    public Material getMapMaterial(String mapId) {
        String raw = storage.getString("maps." + mapId + ".material", "MAP");
        try { return Material.valueOf(raw.toUpperCase()); }
        catch (IllegalArgumentException e) { return Material.MAP; }
    }

    public void setMapMaterial(String mapId, Material material) {
        storage.set("maps." + mapId + ".material", material.name());
        save();
    }

    public String getMapName(String mapId, String fallback) {
        return storage.getString("maps." + mapId + ".name", fallback);
    }

    public void setMapName(String mapId, String name) {
        storage.set("maps." + mapId + ".name", name);
        save();
    }

    public List<String> getMapLore(String mapId) {
        return storage.getStringList("maps." + mapId + ".lore");
    }

    public void setMapLore(String mapId, List<String> lore) {
        storage.set("maps." + mapId + ".lore", lore);
        save();
    }

    // ─── Version items ────────────────────────────────────────────────────────

    public Material getVersionMaterial(String versionId) {
        String raw = storage.getString("versions." + versionId + ".material", "GRASS_BLOCK");
        try { return Material.valueOf(raw.toUpperCase()); }
        catch (IllegalArgumentException e) { return Material.GRASS_BLOCK; }
    }

    public void setVersionMaterial(String versionId, Material material) {
        storage.set("versions." + versionId + ".material", material.name());
        save();
    }

    public String getVersionName(String versionId, String fallback) {
        return storage.getString("versions." + versionId + ".name", fallback);
    }

    public void setVersionName(String versionId, String name) {
        storage.set("versions." + versionId + ".name", name);
        save();
    }

    public List<String> getVersionLore(String versionId) {
        return storage.getStringList("versions." + versionId + ".lore");
    }

    public void setVersionLore(String versionId, List<String> lore) {
        storage.set("versions." + versionId + ".lore", lore);
        save();
    }

    // ─── Join button ──────────────────────────────────────────────────────────

    public Material getJoinMaterial() {
        String raw = storage.getString("join-button.material", "NETHER_STAR");
        try { return Material.valueOf(raw.toUpperCase()); }
        catch (IllegalArgumentException e) { return Material.NETHER_STAR; }
    }

    public void setJoinMaterial(Material material) {
        storage.set("join-button.material", material.name());
        save();
    }

    public String getJoinName() {
        return storage.getString("join-button.name", "&aJoin Server");
    }

    public void setJoinName(String name) {
        storage.set("join-button.name", name);
        save();
    }

    public List<String> getJoinLore() {
        return storage.getStringList("join-button.lore");
    }

    public void setJoinLore(List<String> lore) {
        storage.set("join-button.lore", lore);
        save();
    }
}
