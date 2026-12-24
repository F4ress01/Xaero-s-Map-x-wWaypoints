package pl.xmxwwp;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

final class HiddenStore {
    private final Path file;
    private final Set<String> keys = new HashSet<>();
    private boolean active;
    private boolean worldHidden;
    private boolean dirty;

    HiddenStore(Path file) {
        this.file = file;
        if (!Files.exists(file)) return;
        try {
            JsonObject root = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            active = root.get("active").getAsBoolean();
            worldHidden = root.has("worldHidden") && root.get("worldHidden").getAsBoolean();
            for (JsonElement key : root.getAsJsonArray("keys")) keys.add(key.getAsString());
        } catch (Exception e) {
            LoggerFactory.getLogger("Xaero's Map x wWaypoints").warn("Could not read {}: {}", file, e.getMessage());
        }
    }

    boolean isActive() {
        return active;
    }

    boolean isWorldHidden() {
        return worldHidden;
    }

    boolean toggleWorld() {
        worldHidden = !worldHidden;
        dirty = true;
        save();
        return worldHidden;
    }

    boolean toggle() {
        active = !active;
        dirty = true;
        save();
        return active;
    }

    void remember(String key) {
        dirty |= keys.add(key);
    }

    boolean forget(String key) {
        boolean removed = keys.remove(key);
        dirty |= removed;
        return removed;
    }

    void save() {
        if (!dirty) return;
        JsonObject root = new JsonObject();
        root.addProperty("active", active);
        root.addProperty("worldHidden", worldHidden);
        JsonArray array = new JsonArray();
        for (String key : keys) array.add(key);
        root.add("keys", array);
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, root.toString());
            dirty = false;
        } catch (IOException e) {
            LoggerFactory.getLogger("Xaero's Map x wWaypoints").warn("Could not save {}: {}", file, e.getMessage());
        }
    }
}
