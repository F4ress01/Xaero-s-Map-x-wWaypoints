# Xaero's Map x wWaypoints

**Automatically shows your wWaypoints markers on Xaero's Minimap and Xaero's World Map.**

A lightweight client-side bridge for **Minecraft Fabric (1.20 – 26.4)**. Create, edit, hide, or delete a waypoint in **wWaypoints** and it updates on Xaero's maps automatically within a second.

## Key Features

- **Real-time automatic sync** — keeps Xaero's Minimap and Xaero's World Map up to date with wWaypoints.
- **Safe with manual waypoints** — synced markers use the `[wWP] ` prefix (customizable), so your existing Xaero waypoints are never deleted; only the hide key toggles their visibility.
- **Separate worlds, servers & dimensions** — keeps singleplayer worlds, multiplayer servers, and dimensions isolated.
- **Colors & hidden states** — matches wWaypoints HSV colors to the closest Xaero color and respects hidden markers.
- **Clump support** — syncs wWaypoints v11 clumps alongside regular waypoints.
- **Live-reloading config** — customize behavior in `config/xaeros_map_x_wwaypoints.json` without restarting the game.
- **Client-side only** — works on any server.

## Settings (`config/xaeros_map_x_wwaypoints.json`)

The config file is generated automatically on first launch and reloads live whenever you save changes:

| Setting | Default | Description |
| :--- | :---: | :--- |
| `enabled` | `true` | Turn syncing on or off. |
| `includeClumps` | `true` | Sync wWaypoints v11 clumps. |
| `waypointPrefix` | `"[wWP] "` | Prefix used to identify synced markers in Xaero. |
| `syncHiddenWaypoints` | `true` | If `true`, hidden wWaypoints entries are added to Xaero as disabled; if `false`, they are skipped. |
| `autoColorMatch` | `true` | Match wWaypoints HSV colors to the closest Xaero color. |
| `defaultColor` | `10` | Default Xaero color index (`0–15`, `10` = green). |
| `showCoordinatesInUnnamed` | `true` | Show coordinates in unnamed markers (`Waypoint (X, Z)`). |
| `allowedDimensions` | `[]` | Empty = all dimensions, or e.g. `["minecraft:overworld"]`. |
| `debounceMillis` | `350` | Delay before syncing after file changes (`100–5000` ms). |
| `removeSyncedWhenDisabled` | `true` | Remove synced markers from Xaero when disabled or filtered out. |
| `logSyncSummary` | `true` | Print one short sync summary line in `latest.log`. |

## Keybinds & Settings Screen

- **Sync now** and **Hide/show other waypoints**: unbound by default, set them in Controls.
- **Toggle in-world markers**: hides or shows Xaero and wWaypoints markers in the world; remembered after restart.
- `hideSyncedInWorld` (`true`): synced markers stay on the maps, Xaero does not draw them in-world.
- `hideKeyHidesAll` (`false`): the hide key also hides synced markers.
- `allowedGroups` (`[]`): sync only these wWaypoints groups.
- With **Mod Menu** installed, the main toggles, group selection and a sync button are available in-game.

## Supported Versions

Supports **all 24 Minecraft versions** where both **wWaypoints** and **Xaero's Minimap** are available on Fabric (`1.21.2` is the only gap because Xaero's Minimap was never released for it).

| Minecraft Version | Java | Mod File |
| :--- | :---: | :--- |
| **26.4 – 26.4.1** | 25 | `xaeros-map-x-wwaypoints-1.0.1+mc26.4.jar` |
| **26.3** | 25 | `xaeros-map-x-wwaypoints-1.0.1+mc26.3.jar` |
| **26.2** | 25 | `xaeros-map-x-wwaypoints-1.0.1+mc26.2.jar` |
| **26.1 – 26.1.2** | 25 | `xaeros-map-x-wwaypoints-1.0.1+mc26.1.2.jar` |
| **1.21.11** | 21 | `xaeros-map-x-wwaypoints-1.0.1+mc1.21.11.jar` |
| **1.21.10** | 21 | `xaeros-map-x-wwaypoints-1.0.1+mc1.21.10.jar` |
| **1.21.9** | 21 | `xaeros-map-x-wwaypoints-1.0.1+mc1.21.9.jar` |
| **1.21.8** | 21 | `xaeros-map-x-wwaypoints-1.0.1+mc1.21.8.jar` |
| **1.21.7** | 21 | `xaeros-map-x-wwaypoints-1.0.1+mc1.21.7.jar` |
| **1.21.6** | 21 | `xaeros-map-x-wwaypoints-1.0.1+mc1.21.6.jar` |
| **1.21.5** | 21 | `xaeros-map-x-wwaypoints-1.0.1+mc1.21.5.jar` |
| **1.21.4** | 21 | `xaeros-map-x-wwaypoints-1.0.1+mc1.21.4.jar` |
| **1.21.3** | 21 | `xaeros-map-x-wwaypoints-1.0.1+mc1.21.3.jar` |
| **1.21.1** | 21 | `xaeros-map-x-wwaypoints-1.0.1+mc1.21.1.jar` |
| **1.21** | 21 | `xaeros-map-x-wwaypoints-1.0.1+mc1.21.jar` |
| **1.20.6** | 21 | `xaeros-map-x-wwaypoints-1.0.1+mc1.20.6.jar` |
| **1.20.5** | 21 | `xaeros-map-x-wwaypoints-1.0.1+mc1.20.5.jar` |
| **1.20.4** | 17 | `xaeros-map-x-wwaypoints-1.0.1+mc1.20.4.jar` |
| **1.20.3** | 17 | `xaeros-map-x-wwaypoints-1.0.1+mc1.20.3.jar` |
| **1.20.2** | 17 | `xaeros-map-x-wwaypoints-1.0.1+mc1.20.2.jar` |
| **1.20.1** | 17 | `xaeros-map-x-wwaypoints-1.0.1+mc1.20.1.jar` |
| **1.20** | 17 | `xaeros-map-x-wwaypoints-1.0.1+mc1.20.jar` |

## Requirements & Installation

1. Install **Fabric Loader**, **Fabric API**, **wWaypoints** (by wSmoothie), and **Xaero's Minimap** (plus **Xaero's World Map**, optional).
2. Download the `.jar` matching your Minecraft version.
3. Put it in your `mods` folder and launch Minecraft.

## Credits & License

- Created by **F4ress**
- Licensed under the **MIT License** (see `LICENSE`).
- Unofficial companion mod — does not modify or redistribute **wWaypoints**, **Xaero's Minimap**, or **Xaero's World Map**.
