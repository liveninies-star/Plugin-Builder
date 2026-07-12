# Launcher Plugins

Two Minecraft plugins that turn your private network into a map launcher — switch between Minecraft versions and custom maps from an in-game inventory GUI without manually stopping servers, replacing worlds or changing resource packs.

## Compiled JARs

Ready-to-install JARs are in the `output/` folder:

```
output/
  launcher-velocity-1.0.0.jar   → copy to Velocity's plugins/ folder
  launcher-paper-1.0.0.jar      → copy to lobby server's plugins/ folder
```

---

## Plugins

| Plugin | Platform | Responsibility |
|---|---|---|
| `launcher-velocity` | Velocity | Backend process management, version installation, deployment, downloading, archive extraction, world replacement, resource pack config |
| `launcher-paper` | Paper (lobby only) | Inventory GUI, GUI item configuration commands, forwards deployment requests to Velocity |

---

## Network Layout

```
servers/
  lobby/        ← permanent, never modified by the plugin
  backend/      ← managed dynamically by the Velocity plugin
```

The backend directory is continuously rebuilt whenever a different Minecraft version is needed. There are no per-version server folders.

---

## How It Works

1. Player right-clicks the **compass** in the lobby → opens the launcher menu
2. Player clicks **Select Version & Map** → picks a Minecraft version → picks a map
3. Paper plugin forwards the deploy request to Velocity via plugin messaging
4. Velocity checks whether the required Minecraft version is already installed:
   - **Not installed** → installs it first (download Vanilla server JAR → first-run init → apply config → atomic swap)
   - **Already installed** → skips version installation
5. Velocity runs the map deployment: stop backend → download ZIP → extract world → replace world → configure resource pack → start backend
6. Player clicks the **Join Server** button (independent of deployment) to connect

Players are never transferred automatically. They stay in the lobby and join manually when ready.

---

## Building from Source

Requires Java 17+ and Maven.

```bash
# Build Velocity plugin
cd velocity-plugin
mvn package
# Output: target/launcher-velocity-1.0.0.jar

# Build Paper plugin
cd paper-plugin
mvn package
# Output: target/launcher-paper-1.0.0.jar
```

---

## Installation

### Velocity plugin

1. Copy `output/launcher-velocity-1.0.0.jar` to your Velocity `plugins/` folder.
2. Start Velocity once — config files are generated in `plugins/launcher-velocity/`.
3. Edit the three config files (see below).

### Paper plugin (lobby only)

1. Copy `output/launcher-paper-1.0.0.jar` to your lobby server's `plugins/` folder.
2. Start the lobby server once — `plugins/LauncherPaper/config.yml` is generated.
3. Edit `config.yml` — add your map list (display info only; download URLs live in Velocity).

---

## Velocity Configuration

### `config.yml` — global settings

```yaml
backendDirectory: servers/backend   # path to the single backend dir (relative or absolute)
backendPort: 25566                  # backend listens here; Velocity connects to this
onlineMode: false                   # typically false — Velocity handles auth
levelName: world

# Pattern matched against server stdout to detect readiness.
# Update this for future Minecraft versions if the startup message changes.
readinessPattern: "Done ("
startupTimeoutSeconds: 120
```

### `versions.yml` — Minecraft versions

```yaml
versions:
  1.21.4:
    downloadUrl: "https://piston-data.mojang.com/v1/objects/4707d00eb834b446575d89a61a11b5d548d8c001/server.jar"

  1.20.1:
    downloadUrl: "https://piston-data.mojang.com/v1/objects/84194a2f286ef7c14ed7ce0090dba59902951553/server.jar"

  1.16.5:
    downloadUrl: "https://launcher.mojang.com/v1/objects/1b557e7b033b583cd9f66746b7a9ab1ec1673ced/server.jar"
```

You can use any URL that serves a runnable Vanilla server JAR. The plugin just downloads it and names it `server.jar`.

### `maps.yml` — available maps

```yaml
maps:
  skyblock-1.21.4:
    displayName: "Skyblock"
    description: "Classic Skyblock on 1.21.4"
    version: "1.21.4"
    downloadUrl: "https://example.com/maps/skyblock.zip"
    resourcePackUrl: ""           # omit or leave empty to clear resource pack

  adventure-1.20.1:
    displayName: "Adventure Map"
    description: "A custom adventure map"
    version: "1.20.1"
    downloadUrl: "https://example.com/maps/adventure.zip"
    resourcePackUrl: "https://example.com/packs/adventure.zip"
```

---

## Paper Configuration (`config.yml`)

```yaml
velocity-server: "lobby"       # server name in velocity.toml where Velocity runs
backend-server: "game"         # backend server name in velocity.toml (for join button)
join-button-slot: 4
version-selector-slot: 2
main-menu-title: "&8Launcher"
main-menu-rows: 3

# Maps shown in the GUI — only display info; download URLs stay in Velocity.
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

## Version Installation Flow

When a map requires a version that isn't currently installed:

1. Prepare a fresh temporary directory (`backend-install-<version>/`)
2. Download the Vanilla server JAR → rename to `server.jar`
3. Write `eula.txt` with `eula=true`
4. Start the server once — Minecraft generates its required files
5. Wait for the readiness pattern in stdout (configurable, default: `Done (`)
6. Stop the server cleanly
7. Apply universal backend config to `server.properties` (IP, port, online-mode, level-name)
8. Atomically replace the backend directory: delete old → rename temp into place
9. Record the installed version

If any step fails, the temp directory is cleaned and the existing backend is left untouched.

---

## Archive Structure Detection

The plugin handles any reasonable ZIP layout:

```
Map/world/level.dat          ✓
Adventure/region/level.dat   ✓
Anything/Anything/level.dat  ✓
world/level.dat              ✓
```

It searches recursively for `level.dat` and uses its parent directory as the world root. Result is always placed as `<backendDir>/world/`.

---

## GUI Item Configuration Commands

All GUI items are configurable in-game. Changes are saved immediately.

```
/launcher map <id> material <MATERIAL>
/launcher map <id> name <text with &colors>
/launcher map <id> lore <line 1> | <line 2> | <line 3>

/launcher version <id> material <MATERIAL>
/launcher version <id> name <text>
/launcher version <id> lore <line 1> | <line 2>

/launcher join material <MATERIAL>
/launcher join name <text>
/launcher join lore <line 1> | <line 2>

/launcher reload
```

---

## Plugin Messaging Channel

- Channel: `launcher:main`
- Subchannel `Deploy` (Paper → Velocity): triggers deployment for a map ID
- Subchannel `Status` (Paper → Velocity): requests current backend status

---

## Deployment vs. Join

These are completely separate:

| | Deploy button (map icons) | Join button |
|---|---|---|
| What it does | Installs version (if needed) + deploys map | Connects player to backend |
| When to use | When you want to switch maps | After deployment completes |
| Auto-transfer | Never | N/A — player initiates |

---

## velocity.toml Notes

The backend server entry in `velocity.toml` must remain stable — you do not create new entries per version. Only the backend directory contents change. Example:

```toml
[servers]
lobby = "127.0.0.1:25565"
game = "127.0.0.1:25566"   # backendPort in config.yml

[forced-hosts]
# ...

[try]
# ...
```
