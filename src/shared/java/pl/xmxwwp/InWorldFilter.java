package pl.xmxwwp;

public final class InWorldFilter {
    private static volatile boolean enabled = true;
    private static volatile String prefix = "[wWP] ";

    private static volatile boolean allHidden;

    static void setAllHidden(boolean value) {
        allHidden = value;
    }

    public static boolean isAllHidden() {
        return allHidden;
    }

    static void setEnabled(boolean value) {
        enabled = value;
    }

    static void setPrefix(String value) {
        prefix = value;
    }

    public static boolean hides(String name) {
        return allHidden || enabled && name != null && name.startsWith(prefix);
    }
}
