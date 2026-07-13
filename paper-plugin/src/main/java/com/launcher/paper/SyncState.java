package com.launcher.paper;

import java.util.*;

/**
 * Thread-safe cache of version and map data received from the Velocity plugin.
 *
 * The Velocity plugin is the single authoritative source of this data.
 * This class holds a synchronized copy that is updated automatically
 * every time a SyncData message arrives from Velocity.
 *
 * Nothing in the Paper plugin owns, invents, or duplicates this data.
 * It only caches what Velocity sent.
 */
public class SyncState {

    private volatile Set<String> versionIds = Set.of();
    private volatile Map<String, List<MapMenu.MapInfo>> mapsByVersion = Map.of();
    private volatile Set<String> mapIds = Set.of();

    /**
     * Replaces the cached state with the data received from Velocity.
     * Safe to call from any thread.
     */
    public synchronized void update(Set<String> versions, Map<String, List<MapMenu.MapInfo>> maps) {
        this.versionIds = Collections.unmodifiableSet(new LinkedHashSet<>(versions));
        this.mapsByVersion = Collections.unmodifiableMap(new LinkedHashMap<>(maps));

        Set<String> ids = new LinkedHashSet<>();
        for (List<MapMenu.MapInfo> list : maps.values()) {
            for (MapMenu.MapInfo info : list) {
                ids.add(info.id());
            }
        }
        this.mapIds = Collections.unmodifiableSet(ids);
    }

    /** All version IDs currently known from Velocity. */
    public Set<String> getVersionIds() {
        return versionIds;
    }

    /** Maps grouped by version ID, as received from Velocity. */
    public Map<String, List<MapMenu.MapInfo>> getMapsByVersion() {
        return mapsByVersion;
    }

    /** Flat set of all map IDs across all versions. */
    public Set<String> getMapIds() {
        return mapIds;
    }

    /** True before the first sync response has arrived from Velocity. */
    public boolean isEmpty() {
        return versionIds.isEmpty();
    }
}
