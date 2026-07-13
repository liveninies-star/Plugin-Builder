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
| `launcher-velocity` | Velocity | **Single source of truth** — versions, maps, download URLs, deployment logic, backend process management |
| `launcher-paper` | Paper (lobby only) | GUI presentation, player interaction, forwarding deploy requests to Velocity |

---

## Single Source of Truth Architecture

**The Velocity plugin is the sole owner of all version and map data.**

The Paper plugin never maintains its own copy. When a player joins the lobby, Paper automatically receives the complete version and map catalogue from Velocity via plugin messaging. The GUI menus, `/launcher` commands, and tab completion all operate on this synchronized data.

**Administrators only ever edit the Velocity plugin's configuration files when adding or removing versions and maps. No changes to the Paper plugin are needed.**

### Synchronization flow

```
Player joins lobby
      │
      ▼
Paper sends RequestSync ─────────► Velocity
                                       │ reads versions.yml + maps.yml
                                       │ serialises catalogue
                                       ▼
Paper receives SyncData ◄──────── Velocity
      │
      ▼
SyncState updated
GUI / commands / tab-completion automatically reflect Velocity's catalogue
```

No restart of either plugin is required — the next player join will pull the latest catalogue.

### Plugin messaging channel

- Channel: `launcher:main`
- `RequestSync` (Paper → Velocity): requests current catalogue
- `SyncData` (Velocity → Paper): full version and map catalogue
- `Deploy` (Paper → Velocity): triggers map deployment
- `Status` (Paper → Velocity): requests current backend status

---

## Network Layout

```
servers/
  lobby/        ← permanent, never modified by the plugin
  backend/      ← managed dynamically by the Velocity plugin
```

The backend directory is continuously rebuilt whenever a different Minecraft version or map is needed. There are no per-version server folders.

---

## How It Works

1. Player right-clicks the **compass** in the lobby → opens the launcher menu
2. Player clicks **Select Version & Map** → picks a version (from Velocity's catalogue) → picks a map (from Velocity's catalogue)
3. Paper forwards the deploy request to Velocity via plugin messaging
4. Velocity checks whether the required Minecraft version is already installed:
   - **Not installed** → installs it first (download Vanilla server JAR → first-run init → apply config → safe directory swap)
   - **Already installed** → skips version installation
5. Velocity runs the map deployment: stop backend → download ZIP → extract world → replace world → configure resource pack → start backend
6. Player clicks the **Join Server** button (independent of deployment) to connect

Players are never transferred automatically. They stay in the lobby and join manually when ready.

---

## Building from Source

Requires Java 17+ and Maven.

```bash
cd velocity-plugin && mvn package   # output: target/launcher-velocity-1.0.0.jar
cd paper-plugin   && mvn package   # output: target/launcher-paper-1.0.0.jar
```

---

## Installation

### Velocity plugin

1. Copy `output/launcher-velocity-1.0.0.jar` to your Velocity `plugins/` folder.
2. Start Velocity once — config files are generated in `plugins/launcher-velocity/`.
3. Edit `versions.yml` and `maps.yml` (see below).

### Paper plugin (lobby only)

1. Copy `output/launcher-paper-1.0.0.jar` to your lobby server's `plugins/` folder.
2. Start the lobby server once — `plugins/LauncherPaper/config.yml` is generated.
3. Edit `config.yml` — set `backend-server` and adjust menu layout if needed.
4. **No map or version list is needed here.** That data comes from the Velocity plugin automatically.

---

## Velocity Configuration

All files live in `plugins/launcher-velocity/` on the Velocity server.
**These are the ONLY files to edit when adding or removing versions and maps.**

### `config.yml` — global settings

```yaml
backendDirectory: servers/backend   # relative to Velocity's working directory, or absolute
backendPort: 25566                  # backend listens here; Velocity connects to this
onlineMode: false                   # typically false — Velocity handles auth
levelName: world                    # must match the world folder name inside your map ZIPs
readinessPattern: "Done ("          # stdout string that signals the server is ready
startupTimeoutSeconds: 120
```

### `versions.yml` — Minecraft versions ← edit here to add/remove versions

```yaml
versions:
  1.21.4:
    downloadUrl: "https://piston-data.mojang.com/v1/objects/4707d00eb834b446575d89a61a11b5d548d8c001/server.jar"

  1.20.1:
    downloadUrl: "https://piston-data.mojang.com/v1/objects/84194a2f286ef7c14ed7ce0090dba59902951553/server.jar"

  1.16.5:
    downloadUrl: "https://launcher.mojang.com/v1/objects/1b557e7b033b583cd9f66746b7a9ab1ec1673ced/server.jar"
```

Official server JAR URLs: [mcversions.net](https://mcversions.net)

### `maps.yml` — available maps ← edit here to add/remove maps

```yaml
maps:
  skyblock-1.21.4:
    displayName: "Skyblock"
    description: "Classic Skyblock on 1.21.4"
    version: "1.21.4"
    downloadUrl: "https://your-host.com/maps/skyblock.zip"
    resourcePackUrl: ""           # omit or leave empty to clear resource pack

  adventure-1.20.1:
    displayName: "Adventure Map"
    description: "A custom adventure map"
    version: "1.20.1"
    downloadUrl: "https://your-host.com/maps/adventure.zip"
    resourcePackUrl: "https://your-host.com/packs/adventure.zip"
```

After editing either file, restart the Velocity proxy. The lobby GUI updates automatically on the next player join — **no changes to the Paper plugin are needed**.

---

## Paper Configuration

Files live in `plugins/LauncherPaper/` on the Paper lobby server.

### `config.yml`

```yaml
backend-server: "game"         # must match the server name in velocity.toml
join-button-slot: 4
version-selector-slot: 2
main-menu-title: "&8Launcher"
version-menu-title: "&8Select Version"
map-menu-title: "&8Select Map"
main-menu-rows: 3
```

> **There is no maps or versions section here.** The Paper plugin receives that data
> automatically from the Velocity plugin via plugin messaging. Do not add a local
> map or version list — it would be ignored.

### `gui-items.yml` — visual appearance

Controls item materials, names and lore in the GUI. Edit via in-game commands:

```
/launcher map <mapId> material <MATERIAL>
/launcher map <mapId> name <text with &colours>
/launcher map <mapId> lore <line 1> | <line 2> | <line 3>

/launcher version <versionId> material <MATERIAL>
/launcher version <versionId> name <text>
/launcher version <versionId> lore <line 1> | <line 2>

/launcher join material <MATERIAL>
/launcher join name <text>
/launcher join lore <line 1> | <line 2>

/launcher reload
```

Tab completion for map and version IDs is sourced live from the Velocity plugin's catalogue.

---

## Adding a New Version or Map

**Only edit the Velocity plugin — never touch the Paper plugin:**

1. Add the version to `plugins/launcher-velocity/versions.yml` (if it's a new version)
2. Add the map to `plugins/launcher-velocity/maps.yml`
3. Restart the Velocity proxy

The lobby GUI and `/launcher` commands update automatically on the next player join.

---

## Version Installation Flow

When a map requires a version that isn't currently installed:

1. Prepare a fresh temporary directory (`backend-install-<version>/`)
2. Download the Vanilla server JAR → rename to `server.jar`
3. Write `eula.txt` with `eula=true`
4. Start the server once — Minecraft generates its required files
5. Wait for the readiness pattern in stdout (default: `Done (`)
6. Stop the server cleanly
7. Apply universal backend config to `server.properties`
8. Safe directory swap: rename old backend → backup, move new into place, delete backup
9. Write `.launcher-version` marker so a proxy restart doesn't force a reinstall

If any step fails, the temp directory is cleaned and the existing backend is restored untouched.

---

## Archive Structure Detection

The plugin handles any reasonable ZIP layout:

```
Map/world/level.dat          ✓
Adventure/region/level.dat   ✓
world/level.dat              ✓
```

It searches recursively for `level.dat` and uses its parent directory as the world root, then copies it to `<backendDir>/<levelName>/`.

---

## Deployment vs. Join

| | Deploy (map icons) | Join button |
|---|---|---|
| What it does | Installs version if needed + deploys map | Connects player to backend |
| When to use | When you want to switch maps | After deployment completes |
| Auto-transfer | Never | N/A — player initiates |

---

## `velocity.toml` Notes

The backend server entry must remain stable across deployments:

```toml
[servers]
lobby = "127.0.0.1:25565"
game  = "127.0.0.1:25566"   # must match backendPort in Velocity config.yml

try = ["lobby"]
```
