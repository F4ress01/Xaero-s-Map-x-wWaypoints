# Xaero's Map x wWaypoints

A lightweight client-side mod for **Minecraft 1.21.11 (Fabric)** that automatically syncs your **wWaypoints** markers to **Xaero's Minimap** and **Xaero's World Map** in real time.

## Features

- **Automatic real-time sync** — create, edit, hide, or delete a waypoint in wWaypoints and it updates on both Xaero's Minimap and Xaero's World Map within a second.
- **Safe with your existing Xaero waypoints** — synced markers are prefixed with `[wWP] `, so manually created Xaero waypoints are never modified or removed.
- **Separate worlds & servers** — keeps singleplayer worlds and multiplayer servers completely isolated.
- **Colors & visibility preserved** — converts your wWaypoints colors to the closest matching Xaero color and respects hidden waypoints.
- **Includes wWaypoints v11 clumps** — syncs both standard waypoints and marked clumps.
- **Client-side only** — works on any server without needing to install anything server-side.

## Requirements

- **Minecraft** `1.21.11`
- **Fabric Loader** `>= 0.18.4`
- **Fabric API**
- **wWaypoints** (by wSmoothie)
- **Xaero's Minimap**
- *(Optional)* **Xaero's World Map** — synced waypoints appear on the fullscreen map automatically

## Installation

1. Make sure **Fabric Loader**, **Fabric API**, **wWaypoints**, and **Xaero's Minimap** (plus **Xaero's World Map**, if you use it) are installed in your `mods` folder.
2. Download the latest `xaeros-map-x-wwaypoints-*.jar` file.
3. Place the `.jar` into your Minecraft `mods` folder (for example, `.minecraft/mods/` or your launcher profile's `mods` folder).
4. Launch the game and join a world or server — your wWaypoints markers will sync automatically.

## How It Looks In-Game

- Waypoints synced from wWaypoints start with **`[wWP] `** in Xaero's waypoint list.
- If a waypoint or clump has no custom name in wWaypoints, it is displayed as **`[wWP] Waypoint (X, Z)`** or **`[wWP] Clump (X, Z)`**.
- Do not manually edit waypoints prefixed with `[wWP] ` inside Xaero, as they are refreshed automatically from wWaypoints. Edit or remove them inside wWaypoints instead.

## Troubleshooting

- **My waypoints aren't showing up**
  - Make sure you are using **wWaypoints** (with saved waypoints inside your current world/server) and **Xaero's Minimap** on Minecraft `1.21.11`.
  - Check your game log (`latest.log`) for lines starting with `[Xaero's Map x wWaypoints]`.
- **I only want to hide a synced waypoint**
  - Hide it inside wWaypoints — the mod syncs hidden state automatically.
- **Do I need this on a multiplayer server?**
  - No. It runs completely on your client.

## Credits & License

- Created by **F4ress**
- Licensed under the **MIT License** (see `LICENSE`).
- This is an unofficial companion mod and does not modify or redistribute **wWaypoints**, **Xaero's Minimap**, or **Xaero's World Map**.
