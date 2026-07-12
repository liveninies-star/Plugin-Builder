# Launcher Plugins

Two Minecraft plugins that turn your private network into a map launcher — switch between Minecraft versions and custom maps from an in-game inventory GUI without touching any files manually.

## Plugins

| Plugin | Platform | Responsibility |
|---|---|---|
| `launcher-velocity` | Velocity | Backend process management, deployment, downloading, archive extraction, world replacement, resource pack config |
| `launcher-paper` | Paper (lobby only) | Inventory GUI, GUI item configuration commands, forwards deployment requests to Velocity |

---

## How It Works

1. Player right-clicks the **compass** in the lobby → opens the launcher menu
2. Player clicks **Select Version & Map** → picks a Minecraft version → picks a map
3. Paper plugin sends a deploy request to the Velocity plugin via plugin messaging
4. Velocity orchestrates the full deployment: stops backend → downloads ZIP → extracts world → replaces world → configures resource pack → starts backend
5. Player clicks the **Join Server** button (completely separate from deployment) to connect to the running backend

Players are never transferred automatically. They stay in the lobby and join manually when ready.

---

## Building

Requires Java 17+ and Gradle.

```bash
# Build Velocity plugin
cd velocity-plugin
./gradlew jar
# Output: build/libs/launcher-velocity-1.0.0.jar

# Build Paper plugin
cd paper-plugin
./gradlew jar
# Output: build/libs/launcher-paper-1.0.0.jar
```

---

## Installation

### Velocity plugin

1. Copy `launcher-velocity-1.0.0.jar` into your Velocity `plugins/` folder.
2. Start Velocity once to generate config files in `plugins/launcher-velocity/`.
3. Edit `plugins/launcher-velocity/versions.yml` — define your Minecraft versions.
4. Edit `plugins/launcher-velocity/maps.yml` — define your maps.

### Paper plugin (lobby only)

1. Copy `launcher-paper-1.0.0.jar` into your lobby server's `plugins/` folder.
2. Start the lobby server once to generate `plugins/LauncherPaper/config.yml`.
3. Edit `config.yml` — mirror the map/version display data from the Velocity config.

> The Paper plugin only needs `displayName`, `description`, and `version` for each map.
> Download URLs and resource pack URLs stay in the Velocity plugin's `maps.yml` only.

---

## Velocity Configuration

### `versions.yml`

```yaml
versions:
  1.21.4:
    directory: servers/1.21.4   # relative to Velocity's working directory, or absolute
    serverName: game-1.21.4     # the server name registered in velocity.toml
  1.20.1:
    directory: servers/1.20.1
    serverName: game-1.20.1
```

### `maps.yml`

```yaml
maps:
  skyblock-1.21.4:
    displayName: "Skyblock"
    description: "Classic Skyblock on 1.21.4"
    version: "1.21.4"
    downloadUrl: "https://example.com/maps/skyblock.zip"
    resourcePackUrl: ""           # leave empty to clear resource pack
  adventure-1.20.1:
    displayName: "Adventure Map"
    description: "A custom adventure map"
    version: "1.20.1"
    downloadUrl: "https://example.com/maps/adventure.zip"
    resourcePackUrl: "https://example.com/packs/adventure.zip"
```

---

## Server Start Command

The Velocity plugin looks for a `start.sh` in the server directory first. If found, it runs `bash start.sh`. Otherwise it runs:

```
java -jar <serverDir>/server.jar nogui
```

**Recommended:** create a `start.sh` in each version folder with your preferred JVM flags:

```bash
#!/bin/bash
java -Xms2G -Xmx4G -jar server.jar nogui
```

---

## Paper Configuration

### `config.yml`

```yaml
velocity-server: "lobby"       # server name in velocity.toml where Velocity runs
backend-server: "game"         # backend server name in velocity.toml (for join button)
join-button-slot: 4
version-selector-slot: 2
main-menu-title: "&8Launcher"
main-menu-rows: 3

maps:
  skyblock-1.21.4:
    displayName: "Skyblock"
    description: "Classic Skyblock on 1.21.4"
    version: "1.21.4"
  adventure-1.20.1:
    displayName: "Adventure Map"
    description: "A custom adventure map"
    version: "1.20.1"
```

---

## GUI Item Configuration Commands

All GUI items (map icons, version icons, join button) are configurable in-game. Changes are saved immediately to `gui-items.yml`.

```
/launcher map <mapId> material <MATERIAL>
/launcher map <mapId> name <display name with &colors>
/launcher map <mapId> lore <line 1> | <line 2> | <line 3>

/launcher version <versionId> material <MATERIAL>
/launcher version <versionId> name <display name>
/launcher version <versionId> lore <line 1> | <line 2>

/launcher join material <MATERIAL>
/launcher join name <display name>
/launcher join lore <line 1> | <line 2>

/launcher reload
```

**Examples:**

```
/launcher map skyblock-1.21.4 material GRASS_BLOCK
/launcher map skyblock-1.21.4 name &aSkyblock
/launcher map skyblock-1.21.4 lore &7Classic skyblock survival | &eClick to deploy
/launcher version 1.21.4 material DIAMOND_SWORD
/launcher join material NETHER_STAR
/launcher join name &aJoin Server
```

---

## Archive Structure Detection

The plugin handles any reasonable ZIP layout automatically:

```
Map/world/level.dat          ✓
Adventure/region/level.dat   ✓  
Anything/Anything/level.dat  ✓
world/level.dat              ✓
```

It searches recursively for `level.dat` and uses its parent directory as the world root. The result is always placed as `<serverDir>/world/`.

---

## Deployment Flow

Each deployment (even for the same map) runs the full sequence:

1. Acquire deployment lock (reject concurrent requests)
2. Stop the backend server gracefully (`stop` command → 30s timeout → force kill)
3. Download the map ZIP to a temp file
4. Extract the ZIP, detect the world directory (`level.dat` search)
5. Remove old `world/` from the server directory
6. Copy the new world into `world/`
7. Update `server.properties` resource pack URL (or clear it)
8. Start the backend server
9. Wait for `Done (` in server stdout (readiness detection)
10. Release deployment lock
11. Notify players

Temp files (ZIP + extraction folder) are always cleaned up, even on failure.

---

## Plugin Messaging Channel

- Channel: `launcher:main`
- Paper → Velocity subchannel `Deploy`: triggers a deployment
- Paper → Velocity subchannel `Status`: requests current backend status

---

## Notes

- The join button sends players directly to `backend-server` via the BungeeCord `Connect` subchannel. Make sure that server name matches `velocity.toml`.
- Deployment is locked — only one can run at a time. A second request while one is in progress is rejected with a message to the requester.
- If deployment fails at any step, the lock is released, temp files are cleaned, and players are notified. The plugin never gets stuck in a permanently locked state.
- The compass given on join is how players open the menu. Customize or remove this in `LobbyPlugin.java` if you want a different trigger.
