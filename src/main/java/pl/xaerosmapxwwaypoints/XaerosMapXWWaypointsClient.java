package pl.xaerosmapxwwaypoints;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.server.integrated.IntegratedServer;
import net.minecraft.util.WorldSavePath;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import xaero.common.minimap.waypoints.Waypoint;
import xaero.hud.minimap.BuiltInHudModules;
import xaero.hud.minimap.module.MinimapSession;
import xaero.hud.minimap.waypoint.set.WaypointSet;
import xaero.hud.minimap.world.MinimapWorld;
import xaero.hud.minimap.world.MinimapWorldManager;
import xaero.hud.minimap.world.io.MinimapWorldManagerIO;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.ClosedWatchServiceException;
import java.nio.file.FileSystems;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Main client entrypoint for Xaero's Map x wWaypoints (Minecraft 1.21.11 / Fabric).
 *
 * Matches the real wWaypoints v11 file format (schema: "wwaypoints.dimension"):
 * - Singleplayer: wwaypoints/Worlds/Singleplayer/<World>/minecraft_overworld.json (and other dimensions)
 * - Multiplayer:  wwaypoints/Worlds/Servers/<Server>/minecraft_overworld.json (plus legacy wwaypoints/Worlds/<Server>/)
 * - Ignores "backups/" and "config/" directories as well as ".bak" files.
 * - Parses the "items" array (recursively for nested groups/folders) and optionally "v11Clumps".
 * - Reads "pos": [x, y, z], HSV colors { "h", "s", "v" }, and visibility "display.hidden".
 * - Syncs only waypoints for the active world/server and dimension with the "[wWP] " prefix.
 */
public class XaerosMapXWWaypointsClient implements ClientModInitializer {

    public static final String MOD_ID = "xaeros_map_x_wwaypoints";
    public static final String LOG_NAME = "Xaero's Map x wWaypoints";
    private static final Logger LOGGER = LoggerFactory.getLogger(LOG_NAME);

    /** Fallback prefix when config is unavailable or invalid. */
    private static final String DEFAULT_WAYPOINT_PREFIX = "[wWP] ";

    /** Fallback Xaero color index (0-15) when color data is missing. 10 = green. */
    private static final int DEFAULT_XAERO_COLOR = 10;

    /** Maximum retry attempts when reading a locked or in-progress file. */
    private static final int MAX_READ_RETRIES = 3;

    /** Xaero's 16-color RGB palette (indices 0-15) used for nearest-match HSV conversion. */
    private static final int[][] XAERO_PALETTE_RGB = new int[][]{
            {0, 0, 0},       // 0  black
            {0, 0, 170},     // 1  dark blue
            {0, 170, 0},     // 2  dark green
            {0, 170, 170},   // 3  dark aqua
            {170, 0, 0},     // 4  dark red
            {170, 0, 170},   // 5  dark purple
            {255, 170, 0},   // 6  gold
            {170, 170, 170}, // 7  gray
            {85, 85, 85},    // 8  dark gray
            {85, 85, 255},   // 9  blue
            {85, 255, 85},   // 10 green
            {85, 255, 255},  // 11 aqua
            {255, 85, 85},   // 12 red
            {255, 85, 255},  // 13 light purple
            {255, 255, 85},  // 14 yellow
            {255, 255, 255}  // 15 white
    };

    private final AtomicBoolean running = new AtomicBoolean(false);
    private WatchService watchService;
    private Thread watcherThread;
    private ScheduledExecutorService debounceExecutor;
    private ScheduledFuture<?> pendingSyncTask;
    private final Map<WatchKey, Path> registeredDirs = Collections.synchronizedMap(new HashMap<>());
    private volatile Path worldsRoot;
    private volatile Path configFile;
    private volatile BridgeConfig config = BridgeConfig.defaults();
    private volatile long lastConfigModified = -1L;
    private volatile String lastAppliedPrefix = DEFAULT_WAYPOINT_PREFIX;

    @Override
    public void onInitializeClient() {
        LOGGER.info("[{}] Initializing...", LOG_NAME);

        MinecraftClient client = MinecraftClient.getInstance();
        Path runDir = client.runDirectory.toPath().toAbsolutePath().normalize();
        this.configFile = runDir.resolve("config").resolve(BridgeConfig.FILE_NAME).normalize();
        reloadConfigIfChanged(true);
        this.lastAppliedPrefix = this.config.getWaypointPrefix();
        this.worldsRoot = runDir.resolve("wwaypoints").resolve("Worlds").normalize();

        if (!Files.exists(worldsRoot)) {
            LOGGER.info("[{}] Directory {} does not exist yet — it will be attached automatically once created.",
                    LOG_NAME, worldsRoot);
        }

        startWatcherDaemon();

        // Trigger initial sync as soon as the player joins a world or server
        ClientPlayConnectionEvents.JOIN.register((handler, sender, mc) ->
                scheduleFullSync("world join"));

        // Shut down daemon threads cleanly when the client closes
        ClientLifecycleEvents.CLIENT_STOPPING.register(mc -> stopWatcherDaemon());
    }

    private void startWatcherDaemon() {
        if (!running.compareAndSet(false, true)) {
            return;
        }

        this.debounceExecutor = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread t = new Thread(runnable, "xaeros-map-x-wwaypoints-debounce");
            t.setDaemon(true);
            return t;
        });

        this.watcherThread = new Thread(this::runWatchLoop, "xaeros-map-x-wwaypoints-watcher");
        this.watcherThread.setDaemon(true);
        this.watcherThread.start();
    }

    private void stopWatcherDaemon() {
        if (!running.compareAndSet(true, false)) {
            return;
        }
        LOGGER.info("[{}] Stopping wWaypoints file watcher...", LOG_NAME);

        if (pendingSyncTask != null) {
            pendingSyncTask.cancel(false);
        }
        if (debounceExecutor != null) {
            debounceExecutor.shutdownNow();
        }
        if (watchService != null) {
            try {
                watchService.close();
            } catch (IOException e) {
                LOGGER.debug("[{}] Error closing WatchService: {}", LOG_NAME, e.getMessage());
            }
        }
        if (watcherThread != null) {
            watcherThread.interrupt();
        }
    }

    private void runWatchLoop() {
        try {
            this.watchService = FileSystems.getDefault().newWatchService();

            registerAvailableRoot();
            while (running.get() && registeredDirs.isEmpty()) {
                Thread.sleep(2000L);
                registerAvailableRoot();
            }

            while (running.get()) {
                WatchKey key;
                try {
                    key = watchService.poll(5, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    if (!running.get()) {
                        break;
                    }
                    continue;
                }

                if (key == null) {
                    registerAvailableRoot();
                    continue;
                }

                Path dir = registeredDirs.get(key);
                if (dir == null) {
                    key.reset();
                    continue;
                }

                boolean shouldSync = false;
                for (WatchEvent<?> event : key.pollEvents()) {
                    WatchEvent.Kind<?> kind = event.kind();
                    if (kind == StandardWatchEventKinds.OVERFLOW) {
                        shouldSync = true;
                        continue;
                    }

                    @SuppressWarnings("unchecked")
                    WatchEvent<Path> pathEvent = (WatchEvent<Path>) event;
                    Path child = dir.resolve(pathEvent.context());
                    Path configDir = configFile != null ? configFile.getParent() : null;
                    if (configDir != null && dir.equals(configDir)) {
                        if (child.getFileName() != null
                                && child.getFileName().toString().equalsIgnoreCase(BridgeConfig.FILE_NAME)) {
                            LOGGER.debug("[{}] Config file changed: {}", LOG_NAME, child);
                            shouldSync = true;
                        }
                        continue;
                    }

                    // Ignore backups and wwaypoints/config subdirectories
                    if (isIgnoredPath(child)) {
                        continue;
                    }

                    if (kind == StandardWatchEventKinds.ENTRY_CREATE && Files.isDirectory(child, LinkOption.NOFOLLOW_LINKS)) {
                        registerRecursively(child);
                        shouldSync = true;
                        continue;
                    }

                    String fileName = child.getFileName().toString().toLowerCase(Locale.ROOT);
                    if (fileName.endsWith(".json")) {
                        LOGGER.debug("[{}] Detected {} on file: {}", LOG_NAME, kind.name(), child);
                        shouldSync = true;
                    }
                }

                if (!key.reset()) {
                    registeredDirs.remove(key);
                }

                if (shouldSync) {
                    scheduleFullSync("JSON file changed");
                }
            }
        } catch (ClosedWatchServiceException ignored) {
            // Normal shutdown when closing the game client
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (IOException e) {
            LOGGER.error("[{}] Critical WatchService error: {}", LOG_NAME, e.getMessage(), e);
        }
    }

    private void registerAvailableRoot() {
        registerConfigDir();
        if (worldsRoot != null && Files.isDirectory(worldsRoot)) {
            registerRecursively(worldsRoot);
        }
    }

    private void registerConfigDir() {
        if (configFile == null || watchService == null) {
            return;
        }
        Path configDir = configFile.getParent();
        if (configDir == null || !Files.isDirectory(configDir) || registeredDirs.containsValue(configDir)) {
            return;
        }
        try {
            WatchKey key = configDir.register(
                    watchService,
                    StandardWatchEventKinds.ENTRY_CREATE,
                    StandardWatchEventKinds.ENTRY_MODIFY
            );
            registeredDirs.put(key, configDir);
        } catch (IOException e) {
            LOGGER.warn("[{}] Failed to watch config directory {}: {}", LOG_NAME, configDir, e.getMessage());
        }
    }

    private void reloadConfigIfChanged(boolean force) {
        if (configFile == null) {
            return;
        }
        try {
            long currentModified = Files.exists(configFile)
                    ? Files.getLastModifiedTime(configFile).toMillis()
                    : -1L;
            if (!force && currentModified == lastConfigModified && Files.exists(configFile)) {
                return;
            }
            BridgeConfig loaded = BridgeConfig.loadOrCreate(configFile, LOGGER, LOG_NAME);
            this.config = loaded;
            this.lastConfigModified = Files.exists(configFile)
                    ? Files.getLastModifiedTime(configFile).toMillis()
                    : -1L;
            if (!force && loaded.isLogSyncSummary()) {
                LOGGER.info("[{}] Reloaded config (enabled={}, displayTarget={}).",
                        LOG_NAME, loaded.isEnabled(), loaded.describeDisplayTarget());
            }
        } catch (IOException e) {
            LOGGER.debug("[{}] Could not check config timestamp: {}", LOG_NAME, e.getMessage());
        }
    }

    private void registerRecursively(Path start) {
        if (isIgnoredPath(start)) {
            return;
        }
        try {
            Files.walkFileTree(start, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                    if (isIgnoredPath(dir)) {
                        return FileVisitResult.SKIP_SUBTREE;
                    }
                    if (registeredDirs.containsValue(dir)) {
                        return FileVisitResult.CONTINUE;
                    }
                    try {
                        WatchKey key = dir.register(
                                watchService,
                                StandardWatchEventKinds.ENTRY_CREATE,
                                StandardWatchEventKinds.ENTRY_MODIFY,
                                StandardWatchEventKinds.ENTRY_DELETE
                        );
                        registeredDirs.put(key, dir);
                        LOGGER.info("[{}] Watching directory: {}", LOG_NAME, dir);
                    } catch (IOException e) {
                        LOGGER.warn("[{}] Failed to register directory {}: {}", LOG_NAME, dir, e.getMessage());
                    }
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            LOGGER.warn("[{}] Error scanning directory {}: {}", LOG_NAME, start, e.getMessage());
        }
    }

    private static boolean isIgnoredPath(Path path) {
        for (Path part : path) {
            String segment = part.toString().toLowerCase(Locale.ROOT);
            if (segment.equals("backups") || segment.equals("config")) {
                return true;
            }
        }
        return false;
    }

    private synchronized void scheduleFullSync(String reason) {
        if (!running.get() || debounceExecutor == null || debounceExecutor.isShutdown()) {
            return;
        }
        if (pendingSyncTask != null && !pendingSyncTask.isDone()) {
            pendingSyncTask.cancel(false);
        }
        pendingSyncTask = debounceExecutor.schedule(() -> readAndDispatch(reason),
                this.config.getDebounceMillis(), TimeUnit.MILLISECONDS);
    }

    /**
     * Resolves the active world/server on the client thread, reads matching JSON files off-thread,
     * and applies Xaero updates safely back on the main client thread.
     */
    private void readAndDispatch(String reason) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null) {
            return;
        }

        reloadConfigIfChanged(false);
        BridgeConfig activeConfig = this.config;

        client.execute(() -> {
            if (client.world == null) {
                return;
            }
            WorldTarget target = resolveActiveWorldTarget(client);
            String activeDim = normalizeDimension(client.world.getRegistryKey().getValue().toString());

            debounceExecutor.execute(() -> {
                List<ParsedWaypoint> parsed = activeConfig.shouldSyncToXaero() && activeConfig.isDimensionAllowed(activeDim)
                        ? collectWaypointsForWorld(target, activeDim, activeConfig)
                        : Collections.emptyList();
                client.execute(() -> syncWithXaero(parsed, activeDim, target.label(), reason, activeConfig));
            });
        });
    }

    private WorldTarget resolveActiveWorldTarget(MinecraftClient client) {
        List<Path> candidateDirs = new ArrayList<>();
        String label = "unknown";

        if (client.isInSingleplayer()) {
            IntegratedServer server = client.getServer();
            if (server != null) {
                Path saveRoot = server.getSavePath(WorldSavePath.ROOT).normalize();
                String folderName = saveRoot.getFileName() != null
                        ? saveRoot.getFileName().toString()
                        : server.getSaveProperties().getLevelName();
                label = folderName;

                Path spRoot = worldsRoot.resolve("Singleplayer");
                Path matched = findMatchingSubdir(spRoot, folderName);
                if (matched != null) {
                    candidateDirs.add(matched);
                }
            }
        } else {
            ServerInfo serverEntry = client.getCurrentServerEntry();
            if (serverEntry != null && serverEntry.address != null) {
                String address = serverEntry.address.trim();
                label = address;

                Path serversRoot = worldsRoot.resolve("Servers");
                Path matched = findMatchingSubdir(serversRoot, address);
                if (matched != null) {
                    candidateDirs.add(matched);
                }
                // Legacy/alternative layout: wwaypoints/Worlds/<server_address>/
                Path legacyMatched = findMatchingSubdir(worldsRoot, address);
                if (legacyMatched != null
                        && !legacyMatched.equals(serversRoot)
                        && !legacyMatched.equals(worldsRoot.resolve("Singleplayer"))) {
                    candidateDirs.add(legacyMatched);
                }
            }
        }

        return new WorldTarget(label, candidateDirs);
    }

    /**
     * Matches world/server folder names regardless of spaces, underscores, default port, or case.
     * Examples: "New World" matches "New_World", and "smp.chsrv.pl:25565" matches "smp.chsrv.pl".
     */
    private Path findMatchingSubdir(Path parentDir, String targetName) {
        if (!Files.isDirectory(parentDir) || targetName == null || targetName.isBlank()) {
            return null;
        }
        String normalizedTarget = normalizeKey(targetName);
        String targetNoDefaultPort = normalizeKey(stripDefaultPort(targetName));

        try (var stream = Files.list(parentDir)) {
            Path best = null;
            for (Path child : stream.toList()) {
                if (!Files.isDirectory(child) || child.getFileName() == null) {
                    continue;
                }
                String childName = child.getFileName().toString();
                if (childName.equalsIgnoreCase("Singleplayer")
                        || childName.equalsIgnoreCase("Servers")
                        || childName.equalsIgnoreCase("backups")) {
                    continue;
                }
                String normalizedChild = normalizeKey(childName);
                if (normalizedChild.equals(normalizedTarget) || normalizedChild.equals(targetNoDefaultPort)) {
                    return child;
                }
                if (best == null && childName.equalsIgnoreCase(targetName)) {
                    best = child;
                }
            }
            return best;
        } catch (IOException e) {
            LOGGER.warn("[{}] Failed to list directory {}: {}", LOG_NAME, parentDir, e.getMessage());
            return null;
        }
    }

    private static String stripDefaultPort(String address) {
        if (address.endsWith(":25565")) {
            return address.substring(0, address.length() - 6);
        }
        return address;
    }

    private static String normalizeKey(String raw) {
        return raw.trim()
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9.]+", "_")
                .replaceAll("^_+|_+$", "");
    }

    private List<ParsedWaypoint> collectWaypointsForWorld(WorldTarget target, String activeDim, BridgeConfig cfg) {
        List<ParsedWaypoint> results = new ArrayList<>();
        if (target.directories().isEmpty()) {
            LOGGER.debug("[{}] No wWaypoints directory found for world/server '{}'.", LOG_NAME, target.label());
            return results;
        }

        for (Path worldDir : target.directories()) {
            try (var stream = Files.list(worldDir)) {
                for (Path file : stream.toList()) {
                    if (!Files.isRegularFile(file) || file.getFileName() == null) {
                        continue;
                    }
                    String fileName = file.getFileName().toString();
                    String lower = fileName.toLowerCase(Locale.ROOT);
                    if (!lower.endsWith(".json") || lower.endsWith(".tmp.json")) {
                        continue;
                    }

                    String fileDim = inferDimensionFromFilename(lower);
                    if (!fileDim.equals(activeDim)) {
                        continue;
                    }

                    String content = readFileWithRetry(file);
                    if (content == null || content.isBlank()) {
                        continue;
                    }

                    try {
                        JsonElement rootEl = JsonParser.parseString(content);
                        if (rootEl.isJsonObject()) {
                            parseWWaypointsDimensionFile(rootEl.getAsJsonObject(), fileDim, cfg, results);
                        }
                    } catch (Exception e) {
                        LOGGER.warn("[{}] Failed to parse JSON file {}: {}", LOG_NAME, file, e.getMessage());
                    }
                }
            } catch (IOException e) {
                LOGGER.warn("[{}] Failed to read world directory {}: {}", LOG_NAME, worldDir, e.getMessage());
            }
        }

        return results;
    }

    /**
     * Converts a wWaypoints dimension filename into a Minecraft dimension ID.
     * Examples:
     * - "minecraft_overworld.json" / "overworld.json" -> "minecraft:overworld"
     * - "minecraft_the_nether.json" / "nether.json"   -> "minecraft:the_nether"
     * - "minecraft_the_end.json" / "end.json"         -> "minecraft:the_end"
     */
    private static String inferDimensionFromFilename(String lowerFileName) {
        String base = lowerFileName.endsWith(".json")
                ? lowerFileName.substring(0, lowerFileName.length() - 5)
                : lowerFileName;
        if (base.equals("overworld") || base.equals("minecraft_overworld")) {
            return "minecraft:overworld";
        }
        if (base.equals("nether") || base.equals("the_nether") || base.equals("minecraft_the_nether")) {
            return "minecraft:the_nether";
        }
        if (base.equals("end") || base.equals("the_end") || base.equals("minecraft_the_end")) {
            return "minecraft:the_end";
        }
        int underscoreIdx = base.indexOf('_');
        if (underscoreIdx > 0 && underscoreIdx < base.length() - 1) {
            return base.substring(0, underscoreIdx) + ":" + base.substring(underscoreIdx + 1);
        }
        return normalizeDimension(base);
    }

    /**
     * Parses the wWaypoints v11 schema ("schema": "wwaypoints.dimension"):
     * - "items": [ { "type": "waypoint", "name": "...", "pos": [x, y, z], "color": {h,s,v}, "display": {hidden} } ]
     * - "v11Clumps": [ { "type": "clump", "name": "...", "pos": [x, y, z], "color": {h,s,v}, "display": {hidden} } ]
     */
    private void parseWWaypointsDimensionFile(JsonObject root, String dimension, BridgeConfig cfg, List<ParsedWaypoint> out) {
        if (root.has("items") && root.get("items").isJsonArray()) {
            parseItemArray(root.getAsJsonArray("items"), dimension, "Waypoint", cfg, out);
        }
        if (cfg.isIncludeClumps() && root.has("v11Clumps") && root.get("v11Clumps").isJsonArray()) {
            parseItemArray(root.getAsJsonArray("v11Clumps"), dimension, "Clump", cfg, out);
        }
    }

    private void parseItemArray(JsonArray arr, String dimension, String defaultKind, BridgeConfig cfg, List<ParsedWaypoint> out) {
        for (JsonElement element : arr) {
            if (!element.isJsonObject()) {
                continue;
            }
            JsonObject obj = element.getAsJsonObject();

            // Recurse into nested groups/folders inside "items"
            if (obj.has("items") && obj.get("items").isJsonArray()) {
                parseItemArray(obj.getAsJsonArray("items"), dimension, defaultKind, cfg, out);
            }
            if (obj.has("children") && obj.get("children").isJsonArray()) {
                parseItemArray(obj.getAsJsonArray("children"), dimension, defaultKind, cfg, out);
            }

            String type = safeGetString(obj, "type");
            if (type != null && !type.equalsIgnoreCase("waypoint") && !(cfg.isIncludeClumps() && type.equalsIgnoreCase("clump"))) {
                continue;
            }

            int[] coords = extractCoords(obj);
            if (coords == null) {
                continue;
            }

            int x = coords[0];
            int y = coords[1];
            int z = coords[2];

            String rawName = safeGetString(obj, "name");
            if (rawName == null || rawName.isBlank()) {
                String labelPrefix = (type != null && type.equalsIgnoreCase("clump")) ? "Clump" : defaultKind;
                rawName = cfg.isShowCoordinatesInUnnamed()
                        ? labelPrefix + " (" + x + ", " + z + ")"
                        : labelPrefix;
            } else {
                rawName = rawName.trim();
            }

            boolean enabled = true;
            if (obj.has("display") && obj.get("display").isJsonObject()) {
                JsonObject display = obj.getAsJsonObject("display");
                if (display.has("hidden") && display.get("hidden").isJsonPrimitive()) {
                    enabled = !display.get("hidden").getAsBoolean();
                }
            }

            if (!enabled && !cfg.isSyncHiddenWaypoints()) {
                continue;
            }

            int colorIndex = cfg.isAutoColorMatch()
                    ? parseColorIndex(obj, cfg.getDefaultColor())
                    : cfg.getDefaultColor();
            out.add(new ParsedWaypoint(rawName, x, y, z, dimension, colorIndex, enabled));
        }
    }

    /**
     * Reads coordinates from the "pos": [x, y, z] array (wWaypoints v11)
     * with fallback support for direct x/y/z object fields.
     */
    private static int[] extractCoords(JsonObject obj) {
        if (obj.has("pos") && obj.get("pos").isJsonArray()) {
            JsonArray pos = obj.getAsJsonArray("pos");
            if (pos.size() >= 3) {
                try {
                    return new int[]{
                            (int) Math.round(pos.get(0).getAsDouble()),
                            (int) Math.round(pos.get(1).getAsDouble()),
                            (int) Math.round(pos.get(2).getAsDouble())
                    };
                } catch (Exception ignored) {
                    return null;
                }
            }
        }
        if (obj.has("x") && obj.has("z")) {
            try {
                int x = (int) Math.round(obj.get("x").getAsDouble());
                int y = obj.has("y") ? (int) Math.round(obj.get("y").getAsDouble()) : 64;
                int z = (int) Math.round(obj.get("z").getAsDouble());
                return new int[]{x, y, z};
            } catch (Exception ignored) {
                return null;
            }
        }
        return null;
    }

    /**
     * Converts wWaypoints HSV colors ({ "h": 0..360, "s": 0..1, "v": 0..1 })
     * to the nearest Xaero palette index (0-15).
     */
    private static int parseColorIndex(JsonObject obj, int fallback) {
        if (!obj.has("color") || obj.get("color").isJsonNull()) {
            return fallback;
        }
        JsonElement el = obj.get("color");
        try {
            if (el.isJsonObject()) {
                JsonObject c = el.getAsJsonObject();
                if (c.has("h") && c.has("s") && c.has("v")) {
                    float h = c.get("h").getAsFloat();
                    float s = c.get("s").getAsFloat();
                    float v = c.get("v").getAsFloat();
                    int[] rgb = hsvToRgb(h, s, v);
                    return nearestXaeroColor(rgb[0], rgb[1], rgb[2]);
                }
            } else if (el.isJsonPrimitive() && el.getAsJsonPrimitive().isNumber()) {
                int idx = el.getAsInt();
                if (idx >= 0 && idx <= 15) {
                    return idx;
                }
                int r = (idx >> 16) & 0xFF;
                int g = (idx >> 8) & 0xFF;
                int b = idx & 0xFF;
                return nearestXaeroColor(r, g, b);
            }
        } catch (Exception ignored) {
            // Fall back to default color
        }
        return fallback;
    }

    private static int[] hsvToRgb(float hDeg, float s, float v) {
        float h = ((hDeg % 360f) + 360f) % 360f;
        float c = v * s;
        float x = c * (1f - Math.abs((h / 60f) % 2f - 1f));
        float m = v - c;
        float r1, g1, b1;
        if (h < 60f) {
            r1 = c; g1 = x; b1 = 0f;
        } else if (h < 120f) {
            r1 = x; g1 = c; b1 = 0f;
        } else if (h < 180f) {
            r1 = 0f; g1 = c; b1 = x;
        } else if (h < 240f) {
            r1 = 0f; g1 = x; b1 = c;
        } else if (h < 300f) {
            r1 = x; g1 = 0f; b1 = c;
        } else {
            r1 = c; g1 = 0f; b1 = x;
        }
        return new int[]{
                Math.round((r1 + m) * 255f),
                Math.round((g1 + m) * 255f),
                Math.round((b1 + m) * 255f)
        };
    }

    private static int nearestXaeroColor(int r, int g, int b) {
        int bestIdx = DEFAULT_XAERO_COLOR;
        int bestDist = Integer.MAX_VALUE;
        for (int i = 0; i < XAERO_PALETTE_RGB.length; i++) {
            int dr = r - XAERO_PALETTE_RGB[i][0];
            int dg = g - XAERO_PALETTE_RGB[i][1];
            int db = b - XAERO_PALETTE_RGB[i][2];
            int dist = dr * dr + dg * dg + db * db;
            if (dist < bestDist) {
                bestDist = dist;
                bestIdx = i;
            }
        }
        return bestIdx;
    }

    private String readFileWithRetry(Path file) {
        for (int attempt = 1; attempt <= MAX_READ_RETRIES; attempt++) {
            try {
                return Files.readString(file, StandardCharsets.UTF_8);
            } catch (IOException e) {
                if (attempt == MAX_READ_RETRIES) {
                    LOGGER.warn("[{}] Failed to read file {} after {} attempts: {}",
                            LOG_NAME, file, MAX_READ_RETRIES, e.getMessage());
                    return null;
                }
                try {
                    Thread.sleep(100L * attempt);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return null;
                }
            }
        }
        return null;
    }

    /**
     * Synchronizes parsed waypoints with the active Xaero's Minimap session.
     * Must only be called on the main client thread.
     */
    private void syncWithXaero(List<ParsedWaypoint> incomingWaypoints, String activeDim, String worldLabel, String reason, BridgeConfig cfg) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null || client.world == null) {
            return;
        }

        boolean shouldAdd = cfg.shouldSyncToXaero() && cfg.isDimensionAllowed(activeDim);
        if (!shouldAdd && !cfg.isRemoveSyncedWhenDisabled()) {
            return;
        }

        String prefix = cfg.getWaypointPrefix();
        String previousPrefix = this.lastAppliedPrefix;

        try {
            MinimapSession session = BuiltInHudModules.MINIMAP.getCurrentSession();
            if (session == null) {
                LOGGER.debug("[{}] No active MinimapSession.", LOG_NAME);
                return;
            }

            MinimapWorldManager worldManager = session.getWorldManager();
            if (worldManager == null) {
                LOGGER.debug("[{}] MinimapWorldManager is not available.", LOG_NAME);
                return;
            }

            MinimapWorld currentWorld = worldManager.getCurrentWorld();
            if (currentWorld == null) {
                LOGGER.debug("[{}] No active MinimapWorld in Xaero.", LOG_NAME);
                return;
            }

            WaypointSet currentSet = currentWorld.getCurrentWaypointSet();
            if (currentSet == null) {
                LOGGER.warn("[{}] Active MinimapWorld has no selected WaypointSet.", LOG_NAME);
                return;
            }

            // 1. Remove ONLY waypoints previously added by this mod (current or previous prefix)
            List<Waypoint> toRemove = new ArrayList<>();
            for (Waypoint existing : currentSet.getWaypoints()) {
                if (existing == null || existing.getName() == null) {
                    continue;
                }
                String name = existing.getName();
                if (name.startsWith(prefix) || (previousPrefix != null && !previousPrefix.isEmpty() && name.startsWith(previousPrefix))) {
                    toRemove.add(existing);
                }
            }
            for (Waypoint oldWp : toRemove) {
                currentSet.remove(oldWp);
            }
            int removedCount = toRemove.size();

            // 2. Add current wWaypoints entries when syncing to Xaero is enabled
            int addedCount = 0;
            if (shouldAdd) {
                for (ParsedWaypoint wp : incomingWaypoints) {
                    if (!wp.dimension().equals(activeDim)) {
                        continue;
                    }

                    String displayName = wp.name().startsWith(prefix)
                            ? wp.name()
                            : prefix + wp.name();
                    String initials = buildInitials(wp.name());

                    Waypoint xaeroWaypoint = new Waypoint(
                            wp.x(),
                            wp.y(),
                            wp.z(),
                            displayName,
                            initials,
                            wp.colorIndex()
                    );
                    xaeroWaypoint.setDisabled(!wp.enabled());
                    currentSet.add(xaeroWaypoint);
                    addedCount++;
                }
            }
            this.lastAppliedPrefix = prefix;

            // 3. Persist to disk so both Xaero's Minimap and Xaero's World Map refresh immediately
            MinimapWorldManagerIO worldManagerIO = session.getWorldManagerIO();
            if (worldManagerIO != null) {
                worldManagerIO.saveWorld(currentWorld);
            }

            if (cfg.isLogSyncSummary()) {
                LOGGER.info("[{}] Synced ({}, displayTarget={}) [{} / {}]: removed {}, added {}.",
                        LOG_NAME, reason, cfg.describeDisplayTarget(), worldLabel, activeDim, removedCount, addedCount);
            }
        } catch (NoClassDefFoundError | NoSuchMethodError e) {
            LOGGER.error("[{}] Xaero's Minimap API mismatch: {}", LOG_NAME, e.getMessage());
        } catch (Exception e) {
            LOGGER.error("[{}] Unexpected error while syncing with Xaero: {}", LOG_NAME, e.getMessage(), e);
        }
    }

    private static String buildInitials(String rawName) {
        String clean = rawName.trim();
        if (clean.isEmpty()) {
            return "WP";
        }
        if (clean.startsWith("Waypoint ")) {
            return "WP";
        }
        if (clean.startsWith("Clump ")) {
            return "CL";
        }
        String[] parts = clean.split("\\s+");
        if (parts.length >= 2) {
            return ("" + parts[0].charAt(0) + parts[1].charAt(0)).toUpperCase(Locale.ROOT);
        }
        return clean.substring(0, Math.min(2, clean.length())).toUpperCase(Locale.ROOT);
    }

    private static String normalizeDimension(String dim) {
        String lower = dim.trim().toLowerCase(Locale.ROOT);
        if (lower.equals("overworld") || lower.equals("dim0") || lower.equals("world")) {
            return "minecraft:overworld";
        }
        if (lower.equals("nether") || lower.equals("the_nether") || lower.equals("dim-1")) {
            return "minecraft:the_nether";
        }
        if (lower.equals("end") || lower.equals("the_end") || lower.equals("dim1")) {
            return "minecraft:the_end";
        }
        return lower.contains(":") ? lower : "minecraft:" + lower;
    }

    private static String safeGetString(JsonObject obj, String key) {
        if (obj.has(key) && obj.get(key).isJsonPrimitive()) {
            return obj.get(key).getAsString();
        }
        return null;
    }

    private record WorldTarget(String label, List<Path> directories) {}

    private record ParsedWaypoint(
            String name,
            int x,
            int y,
            int z,
            String dimension,
            int colorIndex,
            boolean enabled
    ) {}
}
