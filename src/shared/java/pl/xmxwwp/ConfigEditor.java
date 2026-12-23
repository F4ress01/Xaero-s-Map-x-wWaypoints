package pl.xmxwwp;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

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
        try {
            Files.writeString(path(), new GsonBuilder().setPrettyPrinting().create().toJson(root));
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
