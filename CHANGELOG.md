# Changelog

## 1.0.0

- Markers now sync after changing dimension, and always go to the world the player is in.
- Initial release of **Xaero's Map x wWaypoints** by **F4ress**.
- Real-time client-side sync from **wWaypoints** v11 JSON files (`items` and `v11Clumps`) to **Xaero's Minimap** and **Xaero's World Map**.
- Added world/server and dimension isolation (singleplayer, multiplayer, Overworld, Nether, End).
- Added HSV-to-Xaero 16-color nearest matching and hidden waypoint state support.
- Added configurable settings file (`config/xaeros_map_x_wwaypoints.json`) with live hot-reload, including:
  - `enabled` master toggle
  - `includeClumps`, `syncHiddenWaypoints`, `autoColorMatch`, `defaultColor`
  - `waypointPrefix`, `showCoordinatesInUnnamed`, `allowedDimensions`
  - `debounceMillis`, `removeSyncedWhenDisabled`, `logSyncSummary`
- Multi-version support covering **24 Minecraft versions (`1.20` – `26.4`)** across 22 release builds (Java 17 for `1.20–1.20.4`, Java 21 for `1.20.5–1.21.11`, Java 25 for `26.1–26.4`).
