package pl.xmxwwp;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class BridgeConfig {
    public static final String FILE_NAME = "xaeros_map_x_wwaypoints.json";

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private final boolean enabled;
    private final boolean includeClumps;
    private final String waypointPrefix;
    private final boolean syncHiddenWaypoints;
    private final boolean autoColorMatch;
    private final int defaultColor;
    private final boolean showCoordinatesInUnnamed;
    private final List<String> allowedDimensions;
    private final long debounceMillis;
    private final boolean removeSyncedWhenDisabled;
    private final boolean logSyncSummary;

    private boolean hideKeyHidesAll;
    private boolean hideSyncedInWorld = true;
    private List<String> allowedGroups = new ArrayList<>();

    private BridgeConfig(
            boolean enabled,
            boolean includeClumps,
            String waypointPrefix,
            boolean syncHiddenWaypoints,
            boolean autoColorMatch,
            int defaultColor,
            boolean showCoordinatesInUnnamed,
            List<String> allowedDimensions,
            long debounceMillis,
            boolean removeSyncedWhenDisabled,
            boolean logSyncSummary
    ) {
        this.enabled = enabled;
        this.includeClumps = includeClumps;
        this.waypointPrefix = waypointPrefix;
        this.syncHiddenWaypoints = syncHiddenWaypoints;
        this.autoColorMatch = autoColorMatch;
        this.defaultColor = defaultColor;
        this.showCoordinatesInUnnamed = showCoordinatesInUnnamed;
        this.allowedDimensions = allowedDimensions;
        this.debounceMillis = debounceMillis;
        this.removeSyncedWhenDisabled = removeSyncedWhenDisabled;
        this.logSyncSummary = logSyncSummary;
    }

    public static BridgeConfig defaults() {
        return new BridgeConfig(
                true,
                true,
                "[wWP] ",
                true,
                true,
                10,
                true,
                new ArrayList<>(),
                350L,
                true,
                true
        );
    }

    public static BridgeConfig loadOrCreate(Path configFile, Logger logger, String logName) {
        try {
            if (!Files.exists(configFile)) {
                BridgeConfig def = defaults();
                def.save(configFile, logger, logName);
                logger.info("[{}] Created default config at {}", logName, configFile);
                return def;
            }

            String content = Files.readString(configFile, StandardCharsets.UTF_8);
            JsonElement el = JsonParser.parseString(content);
            if (!el.isJsonObject()) {
                logger.warn("[{}] Invalid config format in {} — using defaults.", logName, configFile);
                return defaults();
            }

            JsonObject obj = el.getAsJsonObject();
            BridgeConfig def = defaults();

            boolean enabled = getBoolean(obj, "enabled", def.enabled);
            boolean includeClumps = getBoolean(obj, "includeClumps", def.includeClumps);
            String waypointPrefix = getString(obj, "waypointPrefix", def.waypointPrefix);
            if (waypointPrefix == null || waypointPrefix.isEmpty()) {
                logger.warn("[{}] Empty waypointPrefix is unsafe; falling back to '[wWP] '.", logName);
                waypointPrefix = "[wWP] ";
            }
            boolean syncHiddenWaypoints = getBoolean(obj, "syncHiddenWaypoints", def.syncHiddenWaypoints);
            boolean autoColorMatch = getBoolean(obj, "autoColorMatch", def.autoColorMatch);
            int defaultColor = clampInt(getInt(obj, "defaultColor", def.defaultColor), 0, 15);
            boolean showCoords = getBoolean(obj, "showCoordinatesInUnnamed", def.showCoordinatesInUnnamed);
            List<String> allowedDimensions = getStringList(obj, "allowedDimensions");
            long debounceMillis = clampLong(getLong(obj, "debounceMillis", def.debounceMillis), 100L, 5000L);
            boolean removeWhenDisabled = getBoolean(obj, "removeSyncedWhenDisabled", def.removeSyncedWhenDisabled);
            boolean logSummary = getBoolean(obj, "logSyncSummary", def.logSyncSummary);

            BridgeConfig loaded = new BridgeConfig(
                    enabled,
                    includeClumps,
                    waypointPrefix,
                    syncHiddenWaypoints,
                    autoColorMatch,
                    defaultColor,
                    showCoords,
                    allowedDimensions,
                    debounceMillis,
                    removeWhenDisabled,
                    logSummary
            );
            loaded.hideKeyHidesAll = getBoolean(obj, "hideKeyHidesAll", false);
            loaded.allowedGroups = getStringList(obj, "allowedGroups");
            loaded.hideSyncedInWorld = getBoolean(obj, "hideSyncedInWorld", true);
            InWorldFilter.setEnabled(loaded.hideSyncedInWorld);
            InWorldFilter.setPrefix(waypointPrefix);
            return loaded;
        } catch (Exception e) {
            logger.warn("[{}] Failed to read config {}: {} — using defaults.", logName, configFile, e.getMessage());
            return defaults();
        }
    }

    public void save(Path configFile, Logger logger, String logName) {
        try {
            Path parent = configFile.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            JsonObject obj = new JsonObject();
            obj.addProperty("enabled", enabled);
            obj.addProperty("includeClumps", includeClumps);
            obj.addProperty("waypointPrefix", waypointPrefix);
            obj.addProperty("syncHiddenWaypoints", syncHiddenWaypoints);
            obj.addProperty("autoColorMatch", autoColorMatch);
            obj.addProperty("defaultColor", defaultColor);
            obj.addProperty("showCoordinatesInUnnamed", showCoordinatesInUnnamed);
            JsonArray dims = new JsonArray();
            for (String d : allowedDimensions) {
                dims.add(d);
            }
            obj.add("allowedDimensions", dims);
            obj.addProperty("debounceMillis", debounceMillis);
            obj.addProperty("removeSyncedWhenDisabled", removeSyncedWhenDisabled);
            obj.addProperty("logSyncSummary", logSyncSummary);

            obj.addProperty("hideKeyHidesAll", hideKeyHidesAll);
            obj.addProperty("hideSyncedInWorld", hideSyncedInWorld);
            JsonArray groups = new JsonArray();
            for (String group : allowedGroups) groups.add(group);
            obj.add("allowedGroups", groups);

            Files.writeString(configFile, GSON.toJson(obj) + System.lineSeparator(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            logger.warn("[{}] Failed to write default config to {}: {}", logName, configFile, e.getMessage());
        }
    }

    public boolean isDimensionAllowed(String normalizedDim) {
        if (allowedDimensions.isEmpty()) {
            return true;
        }
        String needle = normalizedDim.trim().toLowerCase(Locale.ROOT);
        for (String allowed : allowedDimensions) {
            if (allowed != null && allowed.trim().toLowerCase(Locale.ROOT).equals(needle)) {
                return true;
            }
        }
        return false;
    }

    public boolean isHideKeyHidesAll() {
        return hideKeyHidesAll;
    }

    public boolean hasGroupFilter() {
        return !allowedGroups.isEmpty();
    }

    public boolean isGroupAllowed(String name) {
        return name != null && allowedGroups.stream().anyMatch(name.trim()::equalsIgnoreCase);
    }

    public boolean isEnabled() {
        return enabled;
    }

    public boolean isIncludeClumps() {
        return includeClumps;
    }

    public String getWaypointPrefix() {
        return waypointPrefix;
    }

    public boolean isSyncHiddenWaypoints() {
        return syncHiddenWaypoints;
    }

    public boolean isAutoColorMatch() {
        return autoColorMatch;
    }

    public int getDefaultColor() {
        return defaultColor;
    }

    public boolean isShowCoordinatesInUnnamed() {
        return showCoordinatesInUnnamed;
    }

    public List<String> getAllowedDimensions() {
        return allowedDimensions;
    }

    public long getDebounceMillis() {
        return debounceMillis;
    }

    public boolean isRemoveSyncedWhenDisabled() {
        return removeSyncedWhenDisabled;
    }

    public boolean isLogSyncSummary() {
        return logSyncSummary;
    }

    private static boolean getBoolean(JsonObject obj, String key, boolean fallback) {
        return obj.has(key) && obj.get(key).isJsonPrimitive() ? obj.get(key).getAsBoolean() : fallback;
    }

    private static int getInt(JsonObject obj, String key, int fallback) {
        try {
            return obj.has(key) && obj.get(key).isJsonPrimitive() ? obj.get(key).getAsInt() : fallback;
        } catch (Exception ignored) {
            return fallback;
        }
    }

    private static long getLong(JsonObject obj, String key, long fallback) {
        try {
            return obj.has(key) && obj.get(key).isJsonPrimitive() ? obj.get(key).getAsLong() : fallback;
        } catch (Exception ignored) {
            return fallback;
        }
    }

    private static String getString(JsonObject obj, String key, String fallback) {
        return obj.has(key) && obj.get(key).isJsonPrimitive() ? obj.get(key).getAsString() : fallback;
    }

    private static List<String> getStringList(JsonObject obj, String key) {
        List<String> list = new ArrayList<>();
        if (obj.has(key) && obj.get(key).isJsonArray()) {
            for (JsonElement el : obj.getAsJsonArray(key)) {
                if (el.isJsonPrimitive()) {
                    String s = el.getAsString().trim();
                    if (!s.isEmpty()) {
                        list.add(s);
                    }
                }
            }
        }
        return list;
    }

    private static int clampInt(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static long clampLong(long value, long min, long max) {
        return Math.max(min, Math.min(max, value));
    }
}
