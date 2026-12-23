package pl.xmxwwp;

public final class InWorldFilter {
    private static volatile boolean enabled = true;
    private static volatile String prefix = "[wWP] ";

    static void setEnabled(boolean value) {
        enabled = value;
    }

    static void setPrefix(String value) {
        prefix = value;
    }

    public static boolean hides(String name) {
        return enabled && name != null && name.startsWith(prefix);
    }
}
