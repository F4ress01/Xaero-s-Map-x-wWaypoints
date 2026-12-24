package pl.xmxwwp;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.client.gui.components.StringWidget;

final class SettingsScreen extends Screen {
    private static final String PREFIX = "option.xaeros_map_x_wwaypoints.";
    private final Screen parent;

    SettingsScreen(Screen parent) {
        super(Component.translatable(PREFIX + "title"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int left = width / 2 - 130;
        int y = 28;
        addRenderableWidget(new StringWidget(left, 10, 260, 12, title, font));
        for (String[] option : ConfigEditor.TOGGLES) {
            addRenderableWidget(Button.builder(label(option), button -> {
                ConfigEditor.toggle(option[0], option[1]);
                button.setMessage(label(option));
            }).bounds(left, y, 260, 20).build());
            y += 22;
        }
        addRenderableWidget(Button.builder(Component.translatable(PREFIX + "groups"), button -> minecraft.setScreenAndShow(new GroupsScreen(this, 0))).bounds(left, y, 128, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("key.xaeros_map_x_wwaypoints.sync"), button -> Menu.sync.run()).bounds(left + 132, y, 128, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), button -> onClose()).bounds(left, y + 24, 260, 20).build());
    }

    @Override
    public void onClose() {
        minecraft.setScreenAndShow(parent);
    }

    private static Component label(String[] option) {
        String state = ConfigEditor.get(option[0], option[1]) ? "options.on" : "options.off";
        return Component.translatable(PREFIX + option[0]).append(": ").append(Component.translatable(state));
    }
}
