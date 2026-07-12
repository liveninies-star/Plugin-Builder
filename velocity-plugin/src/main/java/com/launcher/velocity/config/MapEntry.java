package com.launcher.velocity.config;

public class MapEntry {

    private final String id;
    private final String displayName;
    private final String description;
    private final String version;
    private final String downloadUrl;
    private final String resourcePackUrl;

    public MapEntry(String id, String displayName, String description,
                    String version, String downloadUrl, String resourcePackUrl) {
        this.id = id;
        this.displayName = displayName;
        this.description = description;
        this.version = version;
        this.downloadUrl = downloadUrl;
        this.resourcePackUrl = resourcePackUrl;
    }

    public String getId() { return id; }
    public String getDisplayName() { return displayName; }
    public String getDescription() { return description; }
    public String getVersion() { return version; }
    public String getDownloadUrl() { return downloadUrl; }

    public String getResourcePackUrl() {
        return resourcePackUrl == null ? "" : resourcePackUrl;
    }

    public boolean hasResourcePack() {
        return resourcePackUrl != null && !resourcePackUrl.isBlank();
    }
}
