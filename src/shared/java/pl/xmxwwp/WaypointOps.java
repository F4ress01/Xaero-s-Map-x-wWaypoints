package pl.xmxwwp;

import xaero.common.minimap.waypoints.Waypoint;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

final class WaypointOps {
    record SetView(Iterable<Waypoint> items, Consumer<Waypoint> remove, Consumer<Waypoint> add) {}

    record Result(boolean changed, int removed, int added) {}

    static Result apply(List<SetView> sets, SetView current, List<Waypoint> desired, boolean manageSynced,
                        String prefix, String previousPrefix, HiddenStore hidden, String worldKey, boolean hideAll) {
        boolean changed = false;
        int removed = 0;
        int added = 0;

        if (manageSynced) {
            List<List<Waypoint>> found = new ArrayList<>();
            List<String> existing = new ArrayList<>();
            boolean outsideCurrent = false;
            for (SetView set : sets) {
                List<Waypoint> synced = new ArrayList<>();
                for (Waypoint waypoint : set.items()) {
                    if (isSynced(waypoint, prefix, previousPrefix)) {
                        synced.add(waypoint);
                        existing.add(signature(waypoint));
                    }
                }
                outsideCurrent |= set != current && !synced.isEmpty();
                found.add(synced);
            }
            List<String> wanted = new ArrayList<>();
            for (Waypoint waypoint : desired) wanted.add(signature(waypoint));
            Collections.sort(existing);
            Collections.sort(wanted);

            if (outsideCurrent || !existing.equals(wanted)) {
                for (int i = 0; i < sets.size(); i++) {
                    for (Waypoint waypoint : found.get(i)) sets.get(i).remove().accept(waypoint);
                    removed += found.get(i).size();
                }
                for (Waypoint waypoint : desired) current.add().accept(waypoint);
                added = desired.size();
                changed = true;
            }
        }

        for (SetView set : sets) {
            for (Waypoint waypoint : set.items()) {
                if (isSynced(waypoint, prefix, previousPrefix)) continue;
                String key = worldKey + "|" + waypoint.getName() + "|" + waypoint.getX() + "|" + waypoint.getY() + "|" + waypoint.getZ();
                if (hidden.isActive()) {
                    if (!waypoint.isDisabled()) {
                        waypoint.setDisabled(true);
                        hidden.remember(key);
                        changed = true;
                    }
                } else if (hidden.forget(key)) {
                    waypoint.setDisabled(false);
                    changed = true;
                }
            }
        }
        hidden.save();
        return new Result(changed, removed, added);
    }

    private static boolean isSynced(Waypoint waypoint, String prefix, String previousPrefix) {
        String name = waypoint.getName();
        if (name == null) return false;
        return name.startsWith(prefix)
                || (previousPrefix != null && !previousPrefix.isEmpty() && name.startsWith(previousPrefix));
    }

    private static String signature(Waypoint waypoint) {
        return waypoint.getName() + "|" + waypoint.getX() + "|" + waypoint.getY() + "|" + waypoint.getZ()
                + "|" + waypoint.getColor() + "|" + waypoint.isDisabled();
    }
}
