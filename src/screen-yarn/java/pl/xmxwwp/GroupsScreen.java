package pl.xmxwwp;

import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;
import net.minecraft.client.gui.widget.TextWidget;

final class GroupsScreen extends Screen {
    private static final String PREFIX = "option.xaeros_map_x_wwaypoints.";
    private static final int PAGE_SIZE = 6;
    private final Screen parent;
    private final int page;

    GroupsScreen(Screen parent, int page) {
        super(Text.translatable(PREFIX + "groups"));
        this.parent = parent;
        this.page = page;
    }

    @Override
    protected void init() {
        int left = width / 2 - 130;
        java.util.List<String> groups = Menu.groups();
        int pages = Math.max(1, (groups.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        addDrawableChild(new TextWidget(left, 10, 260, 12, title, textRenderer));
        addDrawableChild(new TextWidget(left, 24, 260, 12, Text.translatable(PREFIX + (groups.isEmpty() ? "no_groups" : "groups_hint")), textRenderer));
        int y = 42;
        for (String group : groups.subList(page * PAGE_SIZE, Math.min(groups.size(), (page + 1) * PAGE_SIZE))) {
            addDrawableChild(ButtonWidget.builder(text(group), button -> {
                Menu.toggleGroup(group);
                button.setMessage(text(group));
            }).dimensions(left, y, 260, 20).build());
            y += 22;
        }
        if (pages > 1) {
            addDrawableChild(ButtonWidget.builder(Text.literal((page + 1) + "/" + pages + " >"), button -> client.setScreen(new GroupsScreen(parent, (page + 1) % pages))).dimensions(left, 176, 260, 20).build());
        }
        addDrawableChild(ButtonWidget.builder(Text.translatable("gui.done"), button -> close()).dimensions(left, 200, 260, 20).build());
    }

    @Override
    public void close() {
        client.setScreen(parent);
    }

    private static Text text(String group) {
        return Text.literal(group + ": ").append(Text.translatable(Menu.isGroupOn(group) ? "options.on" : "options.off"));
    }
}
