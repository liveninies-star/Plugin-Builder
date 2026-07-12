package com.launcher.velocity.config;

public class VersionEntry {

    private final String id;
    private final String downloadUrl;

    public VersionEntry(String id, String downloadUrl) {
        this.id = id;
        this.downloadUrl = downloadUrl;
    }

    public String getId() {
        return id;
    }

    public String getDownloadUrl() {
        return downloadUrl;
    }
}
