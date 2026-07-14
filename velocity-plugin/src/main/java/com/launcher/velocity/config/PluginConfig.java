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

    // Global settings (config.yml)
    private String backendDirectory = "servers/backend";
    private int backendPort = 25566;
    private boolean onlineMode = false;
    private String levelName = "world";
    private String readinessPattern = "Done (";
    private long startupTimeoutSeconds = 120;
    private String backendJvmArgs = "-Dio.netty.noUnsafe=true";

    private Map<String, VersionEntry> versions = new LinkedHashMap<>();
    private Map<String, MapEntry> maps = new LinkedHashMap<>();

    public PluginConfig(Logger logger, Path dataDirectory) {
        this.logger = logger;
        this.dataDirectory = dataDirectory;
    }

    public void load() throws IOException {
        loadGlobalConfig();
        loadVersions();
        loadMaps();
        validateMapVersionReferences();
    }

    private void loadGlobalConfig() throws IOException {
        Path path = dataDirectory.resolve("config.yml");
        copyDefaultIfAbsent("config.yml", path);

        Yaml yaml = new Yaml();
        try (InputStream in = Files.newInputStream(path)) {
            Map<String, Object> root = yaml.load(in);
            if (root == null) return;
            backendDirectory = getString(root, "backendDirectory", backendDirectory);
            backendPort = getInt(root, "backendPort", backendPort);
            onlineMode = getBool(root, "onlineMode", onlineMode);
            levelName = getString(root, "levelName", levelName);
            readinessPattern = getString(root, "readinessPattern", readinessPattern);
            startupTimeoutSeconds = getLong(root, "startupTimeoutSeconds", startupTimeoutSeconds);
            backendJvmArgs = getString(root, "backendJvmArgs", backendJvmArgs);
        }
        logger.info("Loaded global config: backend=" + backendDirectory
                + " port=" + backendPort + " readiness='" + readinessPattern + "'");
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
                String downloadUrl = (String) data.get("downloadUrl");
                if (downloadUrl == null) {
                    logger.warning("Version '" + id + "' is missing 'downloadUrl' — skipping.");
                    continue;
                }
                versions.put(id, new VersionEntry(id, downloadUrl));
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

    // ─── Accessors ────────────────────────────────────────────────────────────

    public String getBackendDirectory() { return backendDirectory; }
    public int getBackendPort() { return backendPort; }
    public boolean isOnlineMode() { return onlineMode; }
    public String getLevelName() { return levelName; }
    public String getReadinessPattern() { return readinessPattern; }
    public long getStartupTimeoutSeconds() { return startupTimeoutSeconds; }

    public String getBackendJvmArgs() { return backendJvmArgs; }
    public Map<String, VersionEntry> getVersions() { return Collections.unmodifiableMap(versions); }
    public Map<String, MapEntry> getMaps() { return Collections.unmodifiableMap(maps); }
    public VersionEntry getVersion(String id) { return versions.get(id); }
    public MapEntry getMap(String id) { return maps.get(id); }

    public List<MapEntry> getMapsForVersion(String versionId) {
        List<MapEntry> result = new ArrayList<>();
        for (MapEntry m : maps.values()) {
            if (m.getVersion().equals(versionId)) result.add(m);
        }
        return result;
    }

    // ─── YAML helpers ────────────────────────────────────────────────────────

    private String getString(Map<String, Object> map, String key, String def) {
        Object v = map.get(key);
        return v instanceof String s ? s : def;
    }

    private int getInt(Map<String, Object> map, String key, int def) {
        Object v = map.get(key);
        return v instanceof Number n ? n.intValue() : def;
    }

    private long getLong(Map<String, Object> map, String key, long def) {
        Object v = map.get(key);
        return v instanceof Number n ? n.longValue() : def;
    }

    private boolean getBool(Map<String, Object> map, String key, boolean def) {
        Object v = map.get(key);
        return v instanceof Boolean b ? b : def;
    }
}
