package pl.xmxwwp;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

final class Keys {
    static void register(Runnable sync, Runnable toggleHidden, Runnable toggleInWorld) {
        KeyMapping syncKey = create("key.xaeros_map_x_wwaypoints.sync");
        KeyMapping hideKey = create("key.xaeros_map_x_wwaypoints.hide");
        KeyMapping worldKey = create("key.xaeros_map_x_wwaypoints.world");
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (syncKey.consumeClick()) sync.run();
            while (hideKey.consumeClick()) toggleHidden.run();
            while (worldKey.consumeClick()) toggleInWorld.run();
        });
    }

    static void notify(String key, Object... args) {
        Minecraft client = Minecraft.getInstance();
        if (client.player != null) client.player.sendOverlayMessage(Component.translatable(key, args));
    }

    private static KeyMapping create(String name) {
        return KeyMappingHelper.registerKeyMapping(
                new KeyMapping(name, InputConstants.UNKNOWN.getValue(), KeyMapping.Category.MISC));
    }
}
