package pl.xmxwwp;

import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

final class SettingsScreen extends Screen {
    private static final String PREFIX = "option.xaeros_map_x_wwaypoints.";
    private final Screen parent;

    SettingsScreen(Screen parent) {
        super(Text.translatable(PREFIX + "title"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int left = width / 2 - 130;
        int y = 30;
        for (String[] option : ConfigEditor.TOGGLES) {
            addDrawableChild(ButtonWidget.builder(label(option), button -> {
                ConfigEditor.toggle(option[0], option[1]);
                button.setMessage(label(option));
            }).dimensions(left, y, 260, 20).build());
            y += 24;
        }
        addDrawableChild(ButtonWidget.builder(Text.translatable("gui.done"), button -> close()).dimensions(left, y + 8, 260, 20).build());
    }

    @Override
    public void close() {
        client.setScreen(parent);
    }

    private static Text label(String[] option) {
        String state = ConfigEditor.get(option[0], option[1]) ? "options.on" : "options.off";
        return Text.translatable(PREFIX + option[0]).append(": ").append(Text.translatable(state));
    }
}
