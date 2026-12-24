package pl.xmxwwp;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.client.gui.components.StringWidget;

final class GroupsScreen extends Screen {
    private static final String PREFIX = "option.xaeros_map_x_wwaypoints.";
    private static final int PAGE_SIZE = 6;
    private final Screen parent;
    private final int page;

    GroupsScreen(Screen parent, int page) {
        super(Component.translatable(PREFIX + "groups"));
        this.parent = parent;
        this.page = page;
    }

    @Override
    protected void init() {
        int left = width / 2 - 130;
        java.util.List<String> groups = Menu.groups();
        int pages = Math.max(1, (groups.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        addRenderableWidget(new StringWidget(left, 10, 260, 12, title, font));
        addRenderableWidget(new StringWidget(left, 24, 260, 12, Component.translatable(PREFIX + (groups.isEmpty() ? "no_groups" : "groups_hint")), font));
        int y = 42;
        for (String group : groups.subList(page * PAGE_SIZE, Math.min(groups.size(), (page + 1) * PAGE_SIZE))) {
            addRenderableWidget(Button.builder(text(group), button -> {
                Menu.toggleGroup(group);
                button.setMessage(text(group));
            }).bounds(left, y, 260, 20).build());
            y += 22;
        }
        if (pages > 1) {
            addRenderableWidget(Button.builder(Component.literal((page + 1) + "/" + pages + " >"), button -> minecraft.setScreenAndShow(new GroupsScreen(parent, (page + 1) % pages))).bounds(left, 176, 260, 20).build());
        }
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), button -> onClose()).bounds(left, 200, 260, 20).build());
    }

    @Override
    public void onClose() {
        minecraft.setScreenAndShow(parent);
    }

    private static Component text(String group) {
        return Component.literal(group + ": ").append(Component.translatable(Menu.isGroupOn(group) ? "options.on" : "options.off"));
    }
}
