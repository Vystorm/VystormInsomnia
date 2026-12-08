package at.vystorm.insomnia;

import org.bukkit.plugin.java.JavaPlugin;

/** Bukkit entry point. {@link FullMode#onEnable()} refuses a Core older than {@link #MIN_CORE_VERSION} and disables the plugin. */
public final class VystormInsomniaPlugin extends JavaPlugin {
    static final String MIN_CORE_VERSION = "0.65.0";
    private Mode mode;

    interface Mode {
        void onEnable();
        void onDisable();
        default void reloadRuntimeConfig() {}
    }

    @Override public void onEnable() {
        mode = new FullMode(this);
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
