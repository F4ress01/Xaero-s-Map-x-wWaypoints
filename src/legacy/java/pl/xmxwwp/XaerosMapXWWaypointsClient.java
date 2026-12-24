package pl.xmxwwp;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.server.integrated.IntegratedServer;
import net.minecraft.util.WorldSavePath;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import xaero.common.IXaeroMinimap;
import xaero.common.XaeroMinimapSession;
import xaero.common.minimap.waypoints.Waypoint;
import xaero.common.minimap.waypoints.WaypointSet;
import xaero.common.minimap.waypoints.WaypointWorld;
import xaero.common.minimap.waypoints.WaypointsManager;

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

public class XaerosMapXWWaypointsClient implements ClientModInitializer {
    public static final String MOD_ID = "xaeros_map_x_wwaypoints";
    public static final String LOG_NAME = "Xaero's Map x wWaypoints";
    private static final Logger LOGGER = LoggerFactory.getLogger(LOG_NAME);

    private static final String DEFAULT_WAYPOINT_PREFIX = "[wWP] ";
    private static final int DEFAULT_XAERO_COLOR = 10;
    private static final int MAX_READ_RETRIES = 3;

    private static final int[][] XAERO_PALETTE_RGB = new int[][]{
            {0, 0, 0},
            {0, 0, 170},
            {0, 170, 0},
            {0, 170, 170},
            {170, 0, 0},
            {170, 0, 170},
            {255, 170, 0},
            {170, 170, 170},
            {85, 85, 85},
            {85, 85, 255},
            {85, 255, 85},
            {85, 255, 255},
            {255, 85, 85},
            {255, 85, 255},
            {255, 255, 85},
            {255, 255, 255}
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

    private Object lastClientWorld;
    private Object lastXaeroWorld;
    private Object lastXaeroSet;
    private HiddenStore hidden;

    @Override
    public void onInitializeClient() {
        LOGGER.info("[{}] Initializing (legacy Xaero 24.x bridge)...", LOG_NAME);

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

        this.hidden = new HiddenStore(runDir.resolve("config").resolve("xaeros_map_x_wwaypoints_hidden.json"));
        Keys.register(
                () -> scheduleFullSync("keybind"),
                () -> {
                    Keys.notify("message.xaeros_map_x_wwaypoints." + (hidden.toggle() ? "hidden" : "shown"));
                    scheduleFullSync("visibility");
                },
                () -> Keys.notify("message.xaeros_map_x_wwaypoints." + (toggleWorldMarkers() ? "world_hidden" : "world_shown")));
        InWorldFilter.setAllHidden(hidden.isWorldHidden());
        Menu.sync = () -> scheduleFullSync("keybind");

        startWatcherDaemon();

        ClientPlayConnectionEvents.JOIN.register((handler, sender, mc) ->
                scheduleFullSync("world join"));

        ClientTickEvents.END_CLIENT_TICK.register(this::syncOnWorldChange);

        ClientLifecycleEvents.CLIENT_STOPPING.register(mc -> stopWatcherDaemon());
    }

    private boolean toggleWorldMarkers() {
        boolean value = hidden.toggleWorld();
        InWorldFilter.setAllHidden(value);
        return value;
    }

    private boolean seenAndAllowed(BridgeConfig cfg, String group) {
        Menu.seeGroup(group);
        return cfg.isGroupAllowed(group);
    }

    private void syncOnWorldChange(MinecraftClient client) {
        Object xaeroWorld = null;
        Object xaeroSet = null;
        try {
            XaeroMinimapSession session = XaeroMinimapSession.getCurrentSession();
            if (session != null && session.getWaypointsManager() != null) {
                WaypointWorld autoWorld = session.getWaypointsManager().getAutoWorld();
                xaeroWorld = autoWorld;
                if (autoWorld != null) xaeroSet = autoWorld.getCurrentSet();
            }
        } catch (NoClassDefFoundError | NoSuchMethodError e) {
            return;
        }

        if (client.world == lastClientWorld && xaeroWorld == lastXaeroWorld && xaeroSet == lastXaeroSet) return;

        lastClientWorld = client.world;
        lastXaeroWorld = xaeroWorld;
        lastXaeroSet = xaeroSet;

        if (client.world != null && xaeroWorld != null) scheduleFullSync("world change");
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
                LOGGER.info("[{}] Reloaded config (enabled={}).",
                        LOG_NAME, loaded.isEnabled());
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

    private boolean isIgnoredPath(Path path) {
        Path relative = worldsRoot != null && path.startsWith(worldsRoot) ? worldsRoot.relativize(path) : path.getFileName();
        if (relative == null) return false;
        for (Path part : relative) {
            String segment = part.toString().toLowerCase(Locale.ROOT);
            if (segment.equals("backups") || segment.equals("config")) return true;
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
                List<ParsedWaypoint> parsed = activeConfig.isEnabled() && activeConfig.isDimensionAllowed(activeDim)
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
                .replaceAll("[^\\p{L}\\p{M}\\p{N}.]+", "_")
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

    private void parseWWaypointsDimensionFile(JsonObject root, String dimension, BridgeConfig cfg, List<ParsedWaypoint> out) {
        if (root.has("items") && root.get("items").isJsonArray()) {
            parseItemArray(root.getAsJsonArray("items"), dimension, "Waypoint", cfg, out, false);
        }
        if (cfg.isIncludeClumps() && root.has("v11Clumps") && root.get("v11Clumps").isJsonArray()) {
            parseItemArray(root.getAsJsonArray("v11Clumps"), dimension, "Clump", cfg, out, false);
        }
    }

    private void parseItemArray(JsonArray arr, String dimension, String defaultKind, BridgeConfig cfg, List<ParsedWaypoint> out, boolean allowedByParent) {
        boolean insideAllowed = !cfg.hasGroupFilter() || allowedByParent;
        for (JsonElement element : arr) {
            if (!element.isJsonObject()) {
                continue;
            }
            JsonObject obj = element.getAsJsonObject();

            if (obj.has("items") && obj.get("items").isJsonArray()) {
                parseItemArray(obj.getAsJsonArray("items"), dimension, defaultKind, cfg, out, insideAllowed || seenAndAllowed(cfg, safeGetString(obj, "name")));
            }
            if (obj.has("children") && obj.get("children").isJsonArray()) {
                parseItemArray(obj.getAsJsonArray("children"), dimension, defaultKind, cfg, out, insideAllowed || seenAndAllowed(cfg, safeGetString(obj, "name")));
            }

            String type = safeGetString(obj, "type");
            if (type != null && !type.equalsIgnoreCase("waypoint") && !(cfg.isIncludeClumps() && type.equalsIgnoreCase("clump"))) {
                continue;
            }

            if (!insideAllowed) continue;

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

    private void syncWithXaero(List<ParsedWaypoint> incomingWaypoints, String activeDim, String worldLabel, String reason, BridgeConfig cfg) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null || client.world == null) return;
        if (!normalizeDimension(client.world.getRegistryKey().getValue().toString()).equals(activeDim)) return;

        boolean shouldAdd = cfg.isEnabled() && cfg.isDimensionAllowed(activeDim);
        boolean manageSynced = shouldAdd || cfg.isRemoveSyncedWhenDisabled();
        boolean hideAll = hidden.isActive() && cfg.isHideKeyHidesAll();
        String prefix = cfg.getWaypointPrefix();

        try {
            XaeroMinimapSession session = XaeroMinimapSession.getCurrentSession();
            if (session == null || session.getWaypointsManager() == null) return;
            WaypointWorld currentWorld = session.getWaypointsManager().getAutoWorld();
            if (currentWorld == null) return;
            WaypointSet currentSet = currentWorld.getCurrentSet();
            if (currentSet == null) return;

            List<Waypoint> desired = new ArrayList<>();
            if (shouldAdd) {
                for (ParsedWaypoint wp : incomingWaypoints) {
                    if (!wp.dimension().equals(activeDim)) continue;
                    String displayName = wp.name().startsWith(prefix) ? wp.name() : prefix + wp.name();
                    Waypoint waypoint = new Waypoint(wp.x(), wp.y(), wp.z(), displayName, buildInitials(wp.name()), wp.colorIndex());
                    waypoint.setDisabled(!wp.enabled() || hideAll);
                    desired.add(waypoint);
                }
            }

            WaypointOps.SetView current = null;
            List<WaypointOps.SetView> views = new ArrayList<>();
            for (WaypointSet set : currentWorld.getSets().values()) {
                List<Waypoint> list = set.getList();
                WaypointOps.SetView view = new WaypointOps.SetView(list, list::remove, list::add);
                views.add(view);
                if (set == currentSet) current = view;
            }
            if (current == null) return;

            WaypointOps.Result result = WaypointOps.apply(views, current, desired, manageSynced,
                    prefix, this.lastAppliedPrefix, hidden, worldLabel + "|" + activeDim, hideAll);
            if (manageSynced) this.lastAppliedPrefix = prefix;

            if (result.changed()) {
                IXaeroMinimap modMain = session.getModMain();
                if (modMain != null && modMain.getSettings() != null) modMain.getSettings().saveWaypoints(currentWorld);
                if (cfg.isLogSyncSummary()) {
                    LOGGER.info("[{}] Synced ({}) [{} / {}]: removed {}, added {}.",
                            LOG_NAME, reason, worldLabel, activeDim, result.removed(), result.added());
                }
            }
            if (reason.equals("keybind")) Keys.notify("message.xaeros_map_x_wwaypoints.synced", desired.size());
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
