package pl.xmxwwp;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentSkipListSet;

final class Menu {
    static final Set<String> SEEN_GROUPS = new ConcurrentSkipListSet<>(String.CASE_INSENSITIVE_ORDER);
    static Runnable sync = () -> {};

    static void seeGroup(String name) {
        if (name != null && !name.isBlank()) SEEN_GROUPS.add(name.trim());
    }

    static List<String> groups() {
        Set<String> all = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        all.addAll(SEEN_GROUPS);
        all.addAll(ConfigEditor.allowedGroups());
        return new ArrayList<>(all);
    }

    static boolean isGroupOn(String name) {
        List<String> allowed = ConfigEditor.allowedGroups();
        return allowed.isEmpty() || allowed.stream().anyMatch(name::equalsIgnoreCase);
    }

    static void toggleGroup(String name) {
        List<String> all = groups();
        List<String> allowed = new ArrayList<>(all);
        allowed.removeIf(group -> !isGroupOn(group));
        if (!allowed.removeIf(name::equalsIgnoreCase)) allowed.add(name);
        if (allowed.isEmpty()) return;
        ConfigEditor.setAllowedGroups(allowed.size() == all.size() ? List.of() : allowed);
    }
}
