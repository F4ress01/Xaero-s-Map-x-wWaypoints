package pl.xmxwwp;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;

final class Keys {
    static void register(Runnable sync, Runnable toggleHidden, Runnable toggleInWorld) {
        KeyBinding syncKey = create("key.xaeros_map_x_wwaypoints.sync");
        KeyBinding hideKey = create("key.xaeros_map_x_wwaypoints.hide");
        KeyBinding worldKey = create("key.xaeros_map_x_wwaypoints.world");
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (syncKey.wasPressed()) sync.run();
            while (hideKey.wasPressed()) toggleHidden.run();
            while (worldKey.wasPressed()) toggleInWorld.run();
        });
    }

    static void notify(String key, Object... args) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player != null) client.player.sendMessage(Text.translatable(key, args), true);
    }

    private static KeyBinding create(String name) {
        return KeyBindingHelper.registerKeyBinding(
                new KeyBinding(name, InputUtil.Type.KEYSYM, InputUtil.UNKNOWN_KEY.getCode(), KeyBinding.Category.MISC));
    }
}
