package at.vystorm.insomnia;

import java.util.Arrays;
import java.util.regex.Pattern;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

public final class VystormInsomniaPlugin extends JavaPlugin {
    static final String MIN_CORE_VERSION = "0.65.0";
    private static final Pattern VERSION = Pattern.compile("(\\d+)\\.(\\d+)\\.(\\d+)(?:[-+].*)?");
    private Mode mode;

    interface Mode {
        void onEnable();
        void onDisable();
        default void reloadRuntimeConfig() {}
    }

    static boolean supportsCore(String version) {
        var match = VERSION.matcher(version);
        if (!match.matches()) return false;
        try {
            int[] installed = {Integer.parseInt(match.group(1)), Integer.parseInt(match.group(2)),
                    Integer.parseInt(match.group(3))};
            int[] minimum = Arrays.stream(MIN_CORE_VERSION.split("\\.")).mapToInt(Integer::parseInt).toArray();
            return Arrays.compare(installed, minimum) >= 0;
        } catch (NumberFormatException invalid) {
            return false;
        }
    }

    @Override public void onEnable() {
        Plugin core = getServer().getPluginManager().getPlugin("vystorm_core");
        mode = core != null && core.isEnabled() && supportsCore(core.getDescription().getVersion())
                ? new FullMode(this) : new LiteMode(this);
        mode.onEnable();
    }

    public void reloadRuntimeConfig() {
        if (mode != null) mode.reloadRuntimeConfig();
    }

    @Override public void onDisable() {
        if (mode != null) mode.onDisable();
        mode = null;
    }
}
