package pl.xmxwwp;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

final class ConfigEditor {
    static final String[][] TOGGLES = {
            {"enabled", "true"},
            {"includeClumps", "true"},
            {"syncHiddenWaypoints", "true"},
            {"autoColorMatch", "true"},
            {"showCoordinatesInUnnamed", "true"},
            {"hideKeyHidesAll", "false"},
            {"hideSyncedInWorld", "true"}
    };

    static boolean get(String key, String fallback) {
        JsonObject root = read();
        return root.has(key) ? root.get(key).getAsBoolean() : Boolean.parseBoolean(fallback);
    }

    static void toggle(String key, String fallback) {
        JsonObject root = read();
        boolean value = !get(key, fallback);
        root.addProperty(key, value);
        if (key.equals("hideSyncedInWorld")) InWorldFilter.setEnabled(value);
        write(root);
    }

    static List<String> allowedGroups() {
        List<String> groups = new ArrayList<>();
        JsonObject root = read();
        if (root.has("allowedGroups")) {
            for (JsonElement group : root.getAsJsonArray("allowedGroups")) groups.add(group.getAsString());
        }
        return groups;
    }

    static void setAllowedGroups(List<String> groups) {
        JsonObject root = read();
        JsonArray array = new JsonArray();
        for (String group : groups) array.add(group);
        root.add("allowedGroups", array);
        write(root);
    }

    private static void write(JsonObject root) {
        try {
            Files.writeString(path(), new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(root));
        } catch (IOException e) {
            LoggerFactory.getLogger("Xaero's Map x wWaypoints").warn("Could not save config: {}", e.getMessage());
        }
    }

    private static Path path() {
        return FabricLoader.getInstance().getConfigDir().resolve(BridgeConfig.FILE_NAME);
    }

    private static JsonObject read() {
        try {
            return JsonParser.parseString(Files.readString(path())).getAsJsonObject();
        } catch (Exception e) {
            return new JsonObject();
        }
    }
}
