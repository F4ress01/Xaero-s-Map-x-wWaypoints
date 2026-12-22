# Xaero's Map x wWaypoints

**Automatically show your wWaypoints markers on Xaero's Minimap and Xaero's World Map.**

No manual copying. No duplicate work. Create, edit, hide, or delete a waypoint in **wWaypoints** and it automatically updates on your **Xaero's Minimap** and **Xaero's World Map** within a second.

---

## Short Summary (Modrinth Summary Field)

> Automatically shows your wWaypoints markers on Xaero's Minimap and Xaero's World Map in real time.

---

## Why Use This Mod?

**wWaypoints** is great for marking builds, farms, and multi-block clumps directly in the world — while **Xaero's Minimap** and **Xaero's World Map** give you the best overview of your world. This lightweight, client-side bridge connects the two so you only ever need to manage your waypoints in one place.

### Key Features

- **Real-time automatic sync** — watches your wWaypoints save files and updates Xaero automatically whenever you create, rename, recolor, hide, or delete a marker.
- **Safe with your manual Xaero waypoints** — synced markers are prefixed with `[wWP] ` (customizable), so waypoints you create directly in Xaero are never touched or deleted.
- **Isolated worlds, servers & dimensions** — singleplayer worlds, multiplayer servers, Overworld, Nether, and End stay completely separate.
- **Smart color conversion** — converts wWaypoints HSV colors into the closest matching Xaero color automatically (or lets you use one fixed color).
- **Supports wWaypoints v11 clumps** — syncs both standard waypoints and marked clumps (optional toggle).
- **Customizable settings with live reload** — edit `config/xaeros_map_x_wwaypoints.json` and changes apply in-game within a second without restarting Minecraft.
- **100% client-side** — works on any multiplayer server without needing to install anything on the server.
- **Respects mod licenses** — never modifies, patches, or redistributes wWaypoints, Xaero's Minimap, or Xaero's World Map.

---

## Configuration

On first launch, the mod generates **`config/xaeros_map_x_wwaypoints.json`**. You can edit it anytime — changes are detected and applied automatically without restarting the game.

```json
{
  "enabled": true,
  "displayTarget": "both",
  "includeClumps": true,
  "waypointPrefix": "[wWP] ",
  "syncHiddenWaypoints": true,
  "autoColorMatch": true,
  "defaultColor": 10,
  "showCoordinatesInUnnamed": true,
  "allowedDimensions": [],
  "debounceMillis": 350,
  "removeSyncedWhenDisabled": true,
  "logSyncSummary": true
}
```

### Settings Explained

| Setting | Default | Description |
| :--- | :---: | :--- |
| **`enabled`** | `true` | Master toggle to enable or disable syncing. |
| **`displayTarget`** | `"both"` | Controls where synced markers appear: **`"both"`** (sync to Xaero, leave wWaypoints as-is), **`"xaeros"`** (sync to Xaero*), **`"wwaypoints"`** (do not show synced markers in Xaero), or **`"none"`** (stop showing synced markers in Xaero). |
| **`includeClumps`** | `true` | Syncs wWaypoints v11 clumps in addition to standard waypoints. |
| **`waypointPrefix`** | `"[wWP] "` | Prefix added to synced markers in Xaero so manual Xaero waypoints are never touched. Changing this automatically cleans up markers with the old prefix. |
| **`syncHiddenWaypoints`** | `true` | When `true`, waypoints hidden in wWaypoints are added to Xaero as disabled. When `false`, hidden waypoints are skipped completely. |
| **`autoColorMatch`** | `true` | Matches each wWaypoints color to the closest color in Xaero's 16-color palette. |
| **`defaultColor`** | `10` | Fallback Xaero color index (`0–15`, default `10` = green) used when color matching is disabled or missing. |
| **`showCoordinatesInUnnamed`** | `true` | Displays unnamed markers as `Waypoint (X, Z)` / `Clump (X, Z)` instead of plain `Waypoint` / `Clump`. |
| **`allowedDimensions`** | `[]` | Empty list syncs all dimensions. Add IDs like `["minecraft:overworld", "minecraft:the_nether"]` to limit syncing. |
| **`debounceMillis`** | `350` | Delay in milliseconds before syncing after a file changes (range: `100–5000`). |
| **`removeSyncedWhenDisabled`** | `true` | Automatically removes synced markers from Xaero when disabled, filtered out, or set to `wwaypoints` / `none`. |
| **`logSyncSummary`** | `true` | Logs one short summary line per sync in `latest.log`. |

> **\*Note on `displayTarget: "xaeros"`:** Because this mod respects wWaypoints's license and never modifies wWaypoints's active save files directly, setting `displayTarget` to `"xaeros"` keeps synced markers active in Xaero, while hiding wWaypoints's native 3D marker should be toggled inside wWaypoints itself.

---

## Requirements

- **Fabric Loader**
- **Fabric API**
- **wWaypoints** (by wSmoothie)
- **Xaero's Minimap**
- *(Optional)* **Xaero's World Map** — synced markers appear on the fullscreen map automatically

---

## Supported Minecraft Versions

Supports **24 Minecraft versions (1.20 – 26.4)** via 22 release JARs (`1.21.2` is the only gap because Xaero's Minimap was never released for it):

- **Minecraft 26.x (Java 25):** `26.4 – 26.4.1`, `26.3`, `26.2`, `26.1 – 26.1.2`
- **Minecraft 1.21.x (Java 21):** `1.21.11`, `1.21.10`, `1.21.9`, `1.21.8`, `1.21.7`, `1.21.6`, `1.21.5`, `1.21.4`, `1.21.3`, `1.21.1`, `1.21`
- **Minecraft 1.20.x (Java 21 for 1.20.5–1.20.6, Java 17 for 1.20–1.20.4):** `1.20.6`, `1.20.5`, `1.20.4`, `1.20.3`, `1.20.2`, `1.20.1`, `1.20`

---

## Installation

1. Install **Fabric Loader**, **Fabric API**, **wWaypoints**, and **Xaero's Minimap** (and optionally **Xaero's World Map**).
2. Download the **Xaero's Map x wWaypoints** `.jar` matching your Minecraft version.
3. Put it in your `mods` folder and launch Minecraft.
4. Join a world or server — your wWaypoints markers will sync automatically!

---

## FAQ

**Do I need to install this on a server?**  
No. It is 100% client-side.

**Will this delete my existing Xaero waypoints?**  
No. Only waypoints starting with your configured `waypointPrefix` (default `[wWP] `) are managed by this mod.

**Can I edit synced markers inside Xaero?**  
Edit, hide, or delete them inside **wWaypoints** instead — synced `[wWP] ` markers refresh automatically from your wWaypoints files.

**How do I report a bug or check if it is running?**  
Search your `latest.log` for `[Xaero's Map x wWaypoints]` and open an issue on GitHub with your Minecraft version and log snippet.

---

## Credits & License

- Author: **F4ress**
- License: **MIT License**
- Unofficial companion mod. Does not modify, bundle, or redistribute **wWaypoints**, **Xaero's Minimap**, or **Xaero's World Map**.
