package com.launcher.velocity.config;

import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;

public class PluginConfig {

    private final Logger logger;
    private final Path dataDirectory;

    private Map<String, VersionEntry> versions = new LinkedHashMap<>();
    private Map<String, MapEntry> maps = new LinkedHashMap<>();

    public PluginConfig(Logger logger, Path dataDirectory) {
        this.logger = logger;
        this.dataDirectory = dataDirectory;
    }

    public void load() throws IOException {
        loadVersions();
        loadMaps();
        validateMapVersionReferences();
    }

    private void loadVersions() throws IOException {
        Path path = dataDirectory.resolve("versions.yml");
        copyDefaultIfAbsent("versions.yml", path);

        Yaml yaml = new Yaml();
        try (InputStream in = Files.newInputStream(path)) {
            Map<String, Object> root = yaml.load(in);
            versions.clear();
            if (root == null || !root.containsKey("versions")) return;

            @SuppressWarnings("unchecked")
            Map<String, Object> versionMap = (Map<String, Object>) root.get("versions");
            for (Map.Entry<String, Object> entry : versionMap.entrySet()) {
                String id = entry.getKey();
                @SuppressWarnings("unchecked")
                Map<String, Object> data = (Map<String, Object>) entry.getValue();
                String directory = (String) data.get("directory");
                String serverName = (String) data.get("serverName");
                if (directory == null || serverName == null) {
                    logger.warning("Version '" + id + "' is missing 'directory' or 'serverName' — skipping.");
                    continue;
                }
                versions.put(id, new VersionEntry(id, directory, serverName));
            }
        }
        logger.info("Loaded " + versions.size() + " version(s).");
    }

    private void loadMaps() throws IOException {
        Path path = dataDirectory.resolve("maps.yml");
        copyDefaultIfAbsent("maps.yml", path);

        Yaml yaml = new Yaml();
        try (InputStream in = Files.newInputStream(path)) {
            Map<String, Object> root = yaml.load(in);
            maps.clear();
            if (root == null || !root.containsKey("maps")) return;

            @SuppressWarnings("unchecked")
            Map<String, Object> mapMap = (Map<String, Object>) root.get("maps");
            for (Map.Entry<String, Object> entry : mapMap.entrySet()) {
                String id = entry.getKey();
                @SuppressWarnings("unchecked")
                Map<String, Object> data = (Map<String, Object>) entry.getValue();
                String displayName = (String) data.getOrDefault("displayName", id);
                String description = (String) data.getOrDefault("description", "");
                String version = (String) data.get("version");
                String downloadUrl = (String) data.get("downloadUrl");
                String resourcePackUrl = (String) data.getOrDefault("resourcePackUrl", "");
                if (version == null || downloadUrl == null) {
                    logger.warning("Map '" + id + "' is missing 'version' or 'downloadUrl' — skipping.");
                    continue;
                }
                maps.put(id, new MapEntry(id, displayName, description, version, downloadUrl, resourcePackUrl));
            }
        }
        logger.info("Loaded " + maps.size() + " map(s).");
    }

    private void validateMapVersionReferences() {
        maps.entrySet().removeIf(entry -> {
            if (!versions.containsKey(entry.getValue().getVersion())) {
                logger.warning("Map '" + entry.getKey() + "' references unknown version '"
                        + entry.getValue().getVersion() + "' — skipping.");
                return true;
            }
            return false;
        });
    }

    private void copyDefaultIfAbsent(String resource, Path target) throws IOException {
        if (Files.exists(target)) return;
        Files.createDirectories(target.getParent());
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(resource)) {
            if (in == null) {
                Files.createFile(target);
                return;
            }
            Files.copy(in, target);
        }
    }

    public Map<String, VersionEntry> getVersions() {
        return Collections.unmodifiableMap(versions);
    }

    public Map<String, MapEntry> getMaps() {
        return Collections.unmodifiableMap(maps);
    }

    public VersionEntry getVersion(String id) {
        return versions.get(id);
    }

    public MapEntry getMap(String id) {
        return maps.get(id);
    }

    public List<MapEntry> getMapsForVersion(String versionId) {
        List<MapEntry> result = new ArrayList<>();
        for (MapEntry m : maps.values()) {
            if (m.getVersion().equals(versionId)) result.add(m);
        }
        return result;
    }
}
