package at.vystorm.insomnia.config;

import Vystorm.vystorm_core.config.YamlFilesInterface;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Upgrades older configuration files in place (effects, fatigue pace) and loads them strictly. Server thread (start and reload). */
final class ConfigMigration {
    private ConfigMigration() {}

    static YamlConfiguration strictLoad(YamlFilesInterface yamlFiles, File file) {
        if (!file.isFile()) return new YamlConfiguration();
        try {
            return yamlFiles.loadStrict(file);
        } catch (InvalidConfigurationException failure) {
            // Core names line and column of the YAML error; the file itself is never changed (0.31.1)
            throw new IllegalArgumentException(file.getName() + " has a YAML error at " + failure.getMessage());
        } catch (IOException failure) {
            throw new IllegalArgumentException(file.getName() + " cannot be read: " + firstLine(failure.getMessage()));
        }
    }

    static String firstLine(String text) {
        if (text == null) return "unknown error";
        int newline = text.indexOf('\n');
        return newline < 0 ? text : text.substring(0, newline);
    }

    /** Rescales stored rates once; returns true when the configuration was changed. */
    static boolean migrate(ConfigurationSection config) { return migrate(config, new ArrayList<>()); }

    /**
     * The one-time updates by {@code config_version}; {@code keptOn} receives the hard effects (version 4) that stay on
     * because the admin had given them an own weight.
     */
    static boolean migrate(ConfigurationSection config, List<String> keptOn) {
        boolean changed = false;
        for (var entry : java.util.Map.<String, Object>of(
                "debt_reminder.enabled", false, "debt_reminder.threshold", 50.0,
                "debt_reminder.interval_minutes", 15).entrySet()) {
            if (!config.contains(entry.getKey(), true)) {
                config.set(entry.getKey(), entry.getValue());
                changed = true;
            }
        }
        int version = config.getInt("config_version", 1);
        if (version >= InsomniaConfig.CONFIG_VERSION) return changed;
        if (version < 2) {
            for (String key : List.of("fatigue.base_per_minute", "fatigue.debt_per_minute")) {
                if (config.isSet(key)) config.set(key, config.getDouble(key) / InsomniaConfig.SLOWDOWN);
            }
        }
        if (!config.contains("fatigue.slowdown", true)) {
            // once (config_version is the marker): the new pace only where nobody tuned the rates
            config.set("fatigue.slowdown", ratesAreOldDefaults(config) ? InsomniaConfig.DEFAULT_SLOWDOWN : 1.0);
        }
        if (version < 4) calmEffects(config, keptOn);
        config.set("config_version", InsomniaConfig.CONFIG_VERSION);
        return true;
    }

    /**
     * Version 4 (0.33.0, the calm effects): the hard effects of 0.32.0 (blindness, darkness, sight loss, creeper hiss,
     * zombie steps) are switched off, unless the admin gave one an own weight (then the switch stays as it was); a
     * switch the admin had turned off stays off anyway. The microsleep gets its warning ({@code microsleep.unannounced:
     * false}) and lasts at most two seconds where it still had the old four. The new effects and Second wind are
     * written as switched on.
     */
    static void calmEffects(ConfigurationSection config, List<String> keptOn) {
        for (at.vystorm.insomnia.service.Effect effect : at.vystorm.insomnia.service.Effect.HARD) {
            String weight = "hallucinations.weights." + effect.id();
            boolean ownWeight = config.isSet(weight) && config.get(weight) instanceof Number number
                    && number.intValue() != effect.defaultWeight();
            String path = "hallucinations.effects." + effect.id();
            boolean on = !config.isSet(path) || !(config.get(path) instanceof Boolean b) || b;
            if (ownWeight && on) { keptOn.add(effect.id()); continue; }
            config.set(path, false);
        }
        for (at.vystorm.insomnia.service.Effect effect : at.vystorm.insomnia.service.Effect.values()) {
            if (effect.legacy()) continue;
            if (!config.isSet("hallucinations.effects." + effect.id())) config.set("hallucinations.effects." + effect.id(), true);
            if (!config.isSet("hallucinations.weights." + effect.id())) config.set("hallucinations.weights." + effect.id(), effect.defaultWeight());
        }
        if (!config.isSet("hallucinations.chance_tired")) config.set("hallucinations.chance_tired", 0.03);
        if (!config.isSet("microsleep.unannounced")) config.set("microsleep.unannounced", false);
        if (!config.isSet("microsleep.duration_max_seconds") || (config.get("microsleep.duration_max_seconds") instanceof Number n && n.intValue() == 4)) {
            config.set("microsleep.duration_max_seconds", 2);
            if (config.isSet("microsleep.duration_min_seconds") && config.getInt("microsleep.duration_min_seconds") > 2)
                config.set("microsleep.duration_min_seconds", 2);
        }
        if (!config.isSet("rewards.second_wind.enabled")) config.set("rewards.second_wind.enabled", true);
    }

    static String effectsUpgradeLine(List<String> keptOn) {
        String line = "Hallucinations: the hard effects of 0.32.0 (blindness, darkness, sight loss, creeper hiss, zombie steps)"
                + " are now off and the microsleep warns first. Switch them back on under hallucinations.effects and with"
                + " microsleep.unannounced: true.";
        if (!keptOn.isEmpty()) line += " Kept on because you gave them an own weight: " + String.join(", ", keptOn) + ".";
        return line + " The previous config.yml is in " + InsomniaConfig.PACE_BACKUP + ".";
    }

    /** True when base and debt rate are unset or still hold the 0.32.0 defaults (0.125 and 0.0875). */
    static boolean ratesAreOldDefaults(ConfigurationSection config) {
        return holdsOrUnset(config, "fatigue.base_per_minute", InsomniaConfig.OLD_BASE_PER_MINUTE)
                && holdsOrUnset(config, "fatigue.debt_per_minute", InsomniaConfig.OLD_DEBT_PER_MINUTE);
    }

    static boolean holdsOrUnset(ConfigurationSection config, String key, double old) {
        if (!config.contains(key, true)) return true;
        return config.get(key) instanceof Number number && Math.abs(number.doubleValue() - old) < 1e-9;
    }

    static String paceUpgradeLine(double slowdown) {
        return slowdown == InsomniaConfig.DEFAULT_SLOWDOWN
                ? "Fatigue pace: fatigue.slowdown is now " + InsomniaConfig.DEFAULT_SLOWDOWN + ", players get tired 2.5 times slower than"
                        + " before. Set it to 1.0 for the old pace. The previous config.yml is in " + InsomniaConfig.PACE_BACKUP + "."
                : "Fatigue pace: your own fatigue rates stay as they are (fatigue.slowdown: " + slowdown + "). Set it to "
                        + InsomniaConfig.DEFAULT_SLOWDOWN + " for the new default pace. The previous config.yml is in " + InsomniaConfig.PACE_BACKUP + ".";
    }

    static void backupBeforePace(File file) throws IOException {
        java.nio.file.Path backup = file.toPath().resolveSibling(InsomniaConfig.PACE_BACKUP);
        if (!java.nio.file.Files.exists(backup))
            java.nio.file.Files.copy(file.toPath(), backup, java.nio.file.StandardCopyOption.COPY_ATTRIBUTES);
    }

    /** Fatigue or debt per minute after {@code fatigue.slowdown}: {@code raw / slowdown}, slowdown kept in its range. */
    public static double paced(double raw, double slowdown) {
        double factor = Double.isFinite(slowdown) ? Math.max(InsomniaConfig.MIN_SLOWDOWN, Math.min(InsomniaConfig.MAX_SLOWDOWN, slowdown)) : 1.0;
        return raw / factor;
    }
}
