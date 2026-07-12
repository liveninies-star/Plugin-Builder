package com.launcher.velocity.config;

public class VersionEntry {

    private final String id;
    private final String directory;
    private final String serverName;

    public VersionEntry(String id, String directory, String serverName) {
        this.id = id;
        this.directory = directory;
        this.serverName = serverName;
    }

    public String getId() {
        return id;
    }

    public String getDirectory() {
        return directory;
    }

    public String getServerName() {
        return serverName;
    }
}
