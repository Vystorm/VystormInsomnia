package at.vystorm.insomnia.config;

import Vystorm.vystorm_core._parsersDebuggerEtc.debugger.DebugMessages;
import at.vystorm.insomnia.InsomniaFlags;
import at.vystorm.insomnia.ui.Messages;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Snapshot of config.yml, stimulants.yml and mobs.yml (texts live in the Core language bundle, see {@link Messages}). {@link #reload()} loads and validates new
 * copies first and swaps them in only when everything is valid, so a broken edit never becomes half active.
 */
public final class InsomniaConfig {
    private final JavaPlugin plugin;
    private java.util.function.ToDoubleFunction<Player> volume = p -> 100.0;
    public void personalVolume(java.util.function.ToDoubleFunction<Player> preference) { volume = preference; }
    public float volumeFor(Player player) { return (float) Math.clamp(volume.applyAsDouble(player) / 100.0, 0, 1); }
    private FileConfiguration main;
    private Messages texts;
    private InsomniaFlags flags = InsomniaFlags.NONE;

    public void bindFlags(InsomniaFlags flags) { this.flags = flags; }

    public boolean denied(InsomniaFlags.Key key, Player player) {
        if (worldDisabled(player.getWorld())) return true;
        return flags != InsomniaFlags.NONE && flags.denied(key, player, player.getLocation(), false);
    }

    public boolean deniedAt(InsomniaFlags.Key key, Player player, Location at) {
        if (at != null && worldDisabled(at.getWorld())) return true;
        return flags.denied(key, player, at, false);
    }

    public boolean deniedAt(InsomniaFlags.Key key, Location at) {
        if (at != null && worldDisabled(at.getWorld())) return true;
        return flags.denied(key, null, at, false);
    }

    public boolean deniedOrTell(InsomniaFlags.Key key, Player player, Location at) {
        if (at != null && worldDisabled(at.getWorld())) return true;
        return flags.denied(key, player, at, true);
    }

    /**
     * Worlds where Insomnia does nothing at all (0.37.0, {@code disabled_worlds}): no fatigue, no effects, no sleep
     * handling, no naps, no dream entry from beds there; beds work as in vanilla. Names compare case-insensitively.
     */
    public boolean worldDisabled(org.bukkit.World world) {
        if (world == null || main == null) return false;
        return worldListed(main.getStringList("disabled_worlds"), world.getName());
    }

    public static boolean worldListed(List<String> names, String world) {
        if (names == null || world == null) return false;
        for (String name : names) if (name != null && name.trim().equalsIgnoreCase(world)) return true;
        return false;
    }

    /** Awake players who are AFK (no input for pause-afk threshold) do not hold up the night (0.37.0). */
    public boolean accelerationIgnoresAfk() { return main.getBoolean("sleep.acceleration.ignore_afk", true); }

    /** Short sleep lines: chat, action_bar (default) or off (0.37.0). */
    public at.vystorm.insomnia.service.SleepNotes.Mode sleepMessages() {
        return at.vystorm.insomnia.service.SleepNotes.Mode.parse(main.getString("sleep.messages", "action_bar"));
    }
    private YamlConfiguration stimulants;
    private YamlConfiguration mobs;

    public InsomniaConfig(JavaPlugin plugin) {
        this.plugin = plugin;
        ensureResource("stimulants.yml");
        ensureResource("mobs.yml");
        reload();
    }

    /**
     * Version 2 slows fatigue and sleep debt to a quarter, so every stage lasts four times as long. Version 3 (0.33.0)
     * adds {@code fatigue.slowdown}: 2.5 where the rates were still the defaults, 1.0 (pace unchanged) where an admin
     * had changed them; the file before is kept as {@link #PACE_BACKUP}.
     */
    public static final int CONFIG_VERSION = 4;
    /** The version that brought {@code fatigue.slowdown}. */
    static final int PACE_VERSION = 3;
    static final double SLOWDOWN = 4.0;
    static final double OLD_BASE_PER_MINUTE = 0.125;
    static final double OLD_DEBT_PER_MINUTE = 0.0875;
    /** Default of {@code fatigue.slowdown}: players get tired 2.5 times slower than with 0.32.0. */
    public static final double DEFAULT_SLOWDOWN = 2.5;
    public static final double MIN_SLOWDOWN = 0.5;
    public static final double MAX_SLOWDOWN = 10.0;
    static final String PACE_BACKUP = "config.yml.before-0.33.0";

    /**
     * Loads all files strictly (YAML syntax errors fail), validates them and only then makes them active.
     *
     * @throws IllegalArgumentException with every problem found; the previous configuration stays active
     */
    public void reload() {
        File file = new File(plugin.getDataFolder(), "config.yml");
        YamlConfiguration candidate = strictLoad(file);
        YamlConfiguration defaults = bundledDefaults();
        if (defaults != null) candidate.setDefaults(defaults);
        int fileVersion = candidate.getInt("config_version", 1);
        boolean paceUpgrade = file.isFile() && fileVersion < CONFIG_VERSION;
        List<String> keptOn = new ArrayList<>();
        boolean migrated = migrate(candidate, keptOn);
        YamlConfiguration newStimulants = strictLoad(new File(plugin.getDataFolder(), "stimulants.yml"));
        YamlConfiguration newMobs = strictLoad(new File(plugin.getDataFolder(), "mobs.yml"));

        List<String> errors = validate(candidate, plugin.getServer() != null);
        validateFiniteNumbers(newStimulants, "stimulants.yml: ", errors);
        validateFiniteNumbers(newMobs, "mobs.yml: ", errors);
        if (!errors.isEmpty()) throw new IllegalArgumentException(String.join("; ", errors));

        if (migrated) {
            try {
                if (paceUpgrade) backupBeforePace(file);
                candidate.save(file);
                DebugMessages.mid("[VystormInsomnia/InsomniaConfig] configuration updated to version " + CONFIG_VERSION + ".");
                if (paceUpgrade && fileVersion < PACE_VERSION) plugin.getLogger().info(paceUpgradeLine(candidate.getDouble("fatigue.slowdown", DEFAULT_SLOWDOWN)));
                if (paceUpgrade && fileVersion < 4) plugin.getLogger().info(effectsUpgradeLine(keptOn));
            } catch (IOException failure) {
                DebugMessages.high("[VystormInsomnia/InsomniaConfig] Could not save the migrated configuration: " + failure.getMessage());
            }
        }
        plugin.reloadConfig(); // keeps getConfig() (Core settings dialog) in step with the file
        main = candidate;
        stimulants = newStimulants;
        mobs = newMobs;
    }

    private static YamlConfiguration strictLoad(File file) {
        YamlConfiguration yaml = new YamlConfiguration();
        if (!file.isFile()) return yaml;
        try {
            yaml.load(file);
        } catch (InvalidConfigurationException failure) {
            // line and column of the YAML error; the file itself is never changed (0.31.1)
            throw new IllegalArgumentException(file.getName() + " has a YAML error at " + YamlCheck.describe(failure));
        } catch (IOException failure) {
            throw new IllegalArgumentException(file.getName() + " cannot be read: " + firstLine(failure.getMessage()));
        }
        return yaml;
    }

    private static String firstLine(String text) {
        if (text == null) return "unknown error";
        int newline = text.indexOf('\n');
        return newline < 0 ? text : text.substring(0, newline);
    }

    private YamlConfiguration bundledDefaults() {
        InputStream stream = plugin.getResource("config.yml");
        if (stream == null) return null;
        return YamlConfiguration.loadConfiguration(new InputStreamReader(stream, StandardCharsets.UTF_8));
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
        if (version >= CONFIG_VERSION) return changed;
        if (version < 2) {
            for (String key : List.of("fatigue.base_per_minute", "fatigue.debt_per_minute")) {
                if (config.isSet(key)) config.set(key, config.getDouble(key) / SLOWDOWN);
            }
        }
        if (!config.contains("fatigue.slowdown", true)) {
            // once (config_version is the marker): the new pace only where nobody tuned the rates
            config.set("fatigue.slowdown", ratesAreOldDefaults(config) ? DEFAULT_SLOWDOWN : 1.0);
        }
        if (version < 4) calmEffects(config, keptOn);
        config.set("config_version", CONFIG_VERSION);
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
        return line + " The previous config.yml is in " + PACE_BACKUP + ".";
    }

    /** True when base and debt rate are unset or still hold the 0.32.0 defaults (0.125 and 0.0875). */
    static boolean ratesAreOldDefaults(ConfigurationSection config) {
        return holdsOrUnset(config, "fatigue.base_per_minute", OLD_BASE_PER_MINUTE)
                && holdsOrUnset(config, "fatigue.debt_per_minute", OLD_DEBT_PER_MINUTE);
    }

    private static boolean holdsOrUnset(ConfigurationSection config, String key, double old) {
        if (!config.contains(key, true)) return true;
        return config.get(key) instanceof Number number && Math.abs(number.doubleValue() - old) < 1e-9;
    }

    static String paceUpgradeLine(double slowdown) {
        return slowdown == DEFAULT_SLOWDOWN
                ? "Fatigue pace: fatigue.slowdown is now " + DEFAULT_SLOWDOWN + ", players get tired 2.5 times slower than"
                        + " before. Set it to 1.0 for the old pace. The previous config.yml is in " + PACE_BACKUP + "."
                : "Fatigue pace: your own fatigue rates stay as they are (fatigue.slowdown: " + slowdown + "). Set it to "
                        + DEFAULT_SLOWDOWN + " for the new default pace. The previous config.yml is in " + PACE_BACKUP + ".";
    }

    private static void backupBeforePace(File file) throws IOException {
        java.nio.file.Path backup = file.toPath().resolveSibling(PACE_BACKUP);
        if (!java.nio.file.Files.exists(backup))
            java.nio.file.Files.copy(file.toPath(), backup, java.nio.file.StandardCopyOption.COPY_ATTRIBUTES);
    }

    /** Fatigue or debt per minute after {@code fatigue.slowdown}: {@code raw / slowdown}, slowdown kept in its range. */
    public static double paced(double raw, double slowdown) {
        double factor = Double.isFinite(slowdown) ? Math.max(MIN_SLOWDOWN, Math.min(MAX_SLOWDOWN, slowdown)) : 1.0;
        return raw / factor;
    }

    private void ensureResource(String name) {
        File target = new File(plugin.getDataFolder(), name);
        if (!target.exists()) plugin.saveResource(name, false);
    }

    /** Every problem in the main configuration; empty when it is usable. */
    static List<String> validate(ConfigurationSection config) { return validate(config, false); }

    private static List<String> validate(ConfigurationSection config, boolean itemRegistryAvailable) {
        List<String> errors = new ArrayList<>();
        validateFiniteNumbers(config, "", errors);
        for (String ending : List.of("guardian", "wanderer", "liberator", "sovereign")) {
            String key = "dream.quests.rewards." + ending;
            if (!config.contains(key)) continue;
            List<String> rewards = config.getStringList(key);
            if (rewards.isEmpty() || rewards.size() > 36) errors.add(key + " must contain 1..36 rewards");
            for (String spec : rewards) {
                String[] parts = spec.split(":", -1);
                try {
                    var material = org.bukkit.Material.valueOf(parts[0].trim().toUpperCase(java.util.Locale.ROOT));
                    int count = parts.length == 1 ? 1 : Integer.parseInt(parts[1].trim());
                    if (parts.length > 2 || count < 1 || count > 99 || material == org.bukkit.Material.AIR
                            || (itemRegistryAvailable && (!material.isItem() || count > material.getMaxStackSize())))
                        errors.add(key + ": invalid reward " + spec);
                } catch (IllegalArgumentException ex) { errors.add(key + ": invalid reward " + spec); }
            }
        }
        for (String key : List.of("debt_reminder.threshold", "debt_reminder.interval_minutes")) {
            double value = config.getDouble(key, key.endsWith("threshold") ? 50.0 : 15.0);
            double max = key.endsWith("threshold") ? 100.0 : 1440.0;
            if ((config.contains(key) && !isNumber(config, key)) || !Double.isFinite(value) || value < 1 || value > max)
                errors.add(key + " must be a finite number between 1 and " + max);
        }
        if (config.contains("debt_reminder.enabled") && !config.isBoolean("debt_reminder.enabled"))
            errors.add("debt_reminder.enabled must be a boolean");
        List<Double> stages = stageThresholds(config);
        if (stages.size() != 4 || stages.get(0) < 0 || stages.get(3) > 100
                || !(stages.get(0) < stages.get(1) && stages.get(1) < stages.get(2) && stages.get(2) < stages.get(3))) {
            errors.add("fatigue.stages must contain four ascending values between 0 and 100");
        }
        atLeast(errors, config, "fatigue.update_interval_ticks", 20);
        atLeast(errors, config, "fatigue.base_per_minute", 0);
        atLeast(errors, config, "fatigue.debt_per_minute", 0);
        if (config.isSet("fatigue.slowdown") && (!isNumber(config, "fatigue.slowdown")
                || config.getDouble("fatigue.slowdown") < MIN_SLOWDOWN || config.getDouble("fatigue.slowdown") > MAX_SLOWDOWN))
            errors.add("fatigue.slowdown must be a number between " + format(MIN_SLOWDOWN) + " and " + format(MAX_SLOWDOWN));
        if (config.isSet("fatigue.pause-afk.threshold_seconds")
                && (!isNumber(config, "fatigue.pause-afk.threshold_seconds") || config.getDouble("fatigue.pause-afk.threshold_seconds") < 60)) {
            errors.add("fatigue.pause-afk.threshold_seconds must be a number >= 60");
        }
        atLeast(errors, config, "insomnia_mobs.shards_per_window", 0);
        positive(errors, config, "insomnia_mobs.shard_window_seconds");
        atLeast(errors, config, "insomnia_mobs.shard_diminishing_after", 0);
        atLeast(errors, config, "sleep.fatigue_recovery_per_second", 0);
        atLeast(errors, config, "sleep.debt_recovery_per_second", 0);
        for (String key : List.of("fatigue.dirty_flush_seconds", "activity.mining_window_seconds",
                "activity.combat_window_seconds", "activity.boss_window_seconds", "sleep.falling_asleep_seconds",
                "sleep.light_sleep_seconds", "sleep.deep_sleep_seconds", "sleep.quality_recheck_seconds",
                "hallucinations.check_interval_seconds", "hallucinations.sight_loss_seconds",
                "microsleep.check_interval_seconds", "microsleep.duration_min_seconds",
                "insomnia_mobs.check_interval_seconds", "insomnia_mobs.lifetime_seconds",
                "insomnia_mobs.min_spawn_distance", "rested.duration_minutes")) {
            positive(errors, config, key);
        }
        atLeast(errors, config, "microsleep.cooldown_seconds", 0);
        if (config.getInt("microsleep.duration_max_seconds") < config.getInt("microsleep.duration_min_seconds")) {
            errors.add("microsleep.duration_max_seconds must be >= duration_min_seconds");
        }
        if (config.getInt("insomnia_mobs.max_spawn_distance") < config.getInt("insomnia_mobs.min_spawn_distance")) {
            errors.add("insomnia_mobs.max_spawn_distance must be >= min_spawn_distance");
        }
        for (String key : List.of("hallucinations.chance_tired", "hallucinations.chance_exhausted", "hallucinations.chance_overmuedet",
                "hallucinations.chance_sleep_deprivation", "microsleep.chance_per_check",
                "insomnia_mobs.base_spawn_chance", "rested.hunger_reduction")) {
            probability(errors, config, key);
        }
        errors.addAll(at.vystorm.insomnia.storage.StorageSettings.validate(config));
        for (String key : List.of("microsleep.min_fatigue", "insomnia_mobs.min_fatigue")) {
            double value = config.getDouble(key);
            if (value < 0 || value > 100) errors.add(key + " must be between 0 and 100");
        }
        atLeast(errors, config, "insomnia_mobs.max_per_player", 0);
        atLeast(errors, config, "insomnia_mobs.max_global", 0);
        atLeast(errors, config, "rested.xp_multiplier", 0);
        atLeast(errors, config, "rested.regeneration_per_5_seconds", 0);
        int restRadius = config.getInt("rest.campfire.radius", 3);
        if (restRadius < 1 || restRadius > 8) errors.add("rest.campfire.radius must be 1..8");
        atLeast(errors, config, "rest.campfire.settle_seconds", 0);
        atLeast(errors, config, "rest.campfire.fatigue_per_second", 0);
        double restFloor = config.getDouble("rest.campfire.min_fatigue", 30.0);
        if (restFloor < 0 || restFloor > 100) errors.add("rest.campfire.min_fatigue must be between 0 and 100");
        if (config.getDouble("dream.entry.minimum_fatigue", 40) < 0 || config.getDouble("dream.entry.minimum_fatigue", 40) > 100)
            errors.add("dream.entry.minimum_fatigue must be between 0 and 100");
        positive(errors, config, "dream.duration.minimum_minutes");
        positive(errors, config, "dream.duration.maximum_minutes");
        if (config.getInt("dream.duration.maximum_minutes", 20) < config.getInt("dream.duration.minimum_minutes", 5))
            errors.add("dream.duration.maximum_minutes must be >= minimum_minutes");
        positive(errors, config, "dream.entry.cooldown_seconds");
        int density = config.getInt("dream.world.decoration_density", 100);
        if (density < 0 || density > 100) errors.add("dream.world.decoration_density must be 0..100");
        for (String key : List.of("sky_island_density", "natural_accent_density", "natural_object_density")) {
            int value = config.getInt("dream.world." + key, key.equals("sky_island_density") ? 100 : 65);
            if (value < 0 || value > 100) errors.add("dream.world." + key + " must be 0..100");
        }
        int delay = config.getInt("dream.towers.transition_millis", 750);
        if (delay < 0 || delay > 3000) errors.add("dream.towers.transition_millis must be 0..3000");
        int cooldown = config.getInt("dream.towers.cooldown_seconds", 3);
        if (cooldown < 1 || cooldown > 60) errors.add("dream.towers.cooldown_seconds must be 1..60");
        if (config.isSet("dream.deadline.warning_seconds")
                && config.getIntegerList("dream.deadline.warning_seconds").stream().anyMatch(v -> v <= 0))
            errors.add("dream.deadline.warning_seconds entries must be > 0");
        if (config.isSet("dream.nightmare.wave_mobs")
                && config.getIntegerList("dream.nightmare.wave_mobs").stream().anyMatch(v -> v < 1 || v > 32))
            errors.add("dream.nightmare.wave_mobs entries must be between 1 and 32");
        if (config.getIntegerList("dream.nightmare.wave_mobs").size() > 5)
            errors.add("dream.nightmare.wave_mobs must contain at most five waves");
        if (config.getDouble("dream.duration.maximum_fatigue", 80.0) <= config.getDouble("dream.entry.minimum_fatigue", 40.0))
            errors.add("dream.duration.maximum_fatigue must be greater than dream.entry.minimum_fatigue");
        for (String preset : at.vystorm.insomnia.sleep.SleepPreferences.PRESETS) {
            String key = "sleep.dialog.presets." + preset;
            if (!config.isSet(key)) continue;
            String value = config.getString(key, "");
            if (value != null && !value.isBlank() && at.vystorm.insomnia.sleep.WakeTimes.parseClock(value) < 0)
                errors.add(key + " must be a clock time hh:mm (00:00-23:59) or '' to hide it");
        }
        for (String key : List.of("sleep.acceleration.min_speed", "sleep.acceleration.max_speed")) {
            if (config.isSet(key) && (!isNumber(config, key) || config.getDouble(key) < 1.0 || config.getDouble(key) > 100.0))
                errors.add(key + " must be a number between 1 and 100");
        }
        if (config.getDouble("sleep.acceleration.max_speed", 10.0) < config.getDouble("sleep.acceleration.min_speed", 2.0))
            errors.add("sleep.acceleration.max_speed must be >= min_speed");
        if (config.isSet("sleep.acceleration.curve") && (!isNumber(config, "sleep.acceleration.curve")
                || config.getDouble("sleep.acceleration.curve") < 0.1 || config.getDouble("sleep.acceleration.curve") > 5.0))
            errors.add("sleep.acceleration.curve must be a number between 0.1 and 5");
        return errors;
    }

    private static void validateFiniteNumbers(ConfigurationSection config, String prefix, List<String> errors) {
        config.getValues(true).forEach((key, value) -> validateFiniteValue(prefix + key, value, errors));
    }

    private static void validateFiniteValue(String key, Object value, List<String> errors) {
        if (value instanceof Number number && !Double.isFinite(number.doubleValue())) {
            errors.add(key + " = " + number);
        } else if (value instanceof List<?> values) {
            for (int i = 0; i < values.size(); i++) validateFiniteValue(key + "[" + i + "]", values.get(i), errors);
        } else if (value instanceof java.util.Map<?, ?> values) {
            values.forEach((name, entry) -> validateFiniteValue(key + "." + name, entry, errors));
        }
    }

    private static void atLeast(List<String> errors, ConfigurationSection config, String key, double min) {
        if (!config.isSet(key)) return;
        if (!isNumber(config, key) || config.getDouble(key) < min) errors.add(key + " must be a number >= " + format(min));
    }

    private static void positive(List<String> errors, ConfigurationSection config, String key) {
        if (!config.isSet(key)) return;
        if (!isNumber(config, key) || config.getDouble(key) <= 0) errors.add(key + " must be a number > 0");
    }

    private static void probability(List<String> errors, ConfigurationSection config, String key) {
        if (!config.isSet(key)) return;
        double value = config.getDouble(key);
        if (!isNumber(config, key) || value < 0 || value > 1) errors.add(key + " must be between 0 and 1");
    }

    private static boolean isNumber(ConfigurationSection config, String key) {
        return config.get(key) instanceof Number;
    }

    private static String format(double value) {
        return value == Math.rint(value) ? Long.toString((long) value) : Double.toString(value);
    }

    public boolean fatigueEnabled() { return main.getBoolean("fatigue.enabled", true); }
    public boolean debtReminderEnabled() { return main.getBoolean("debt_reminder.enabled", false); }
    public double debtReminderThreshold() { return main.getDouble("debt_reminder.threshold", 50.0); }
    public long debtReminderIntervalMillis() { return (long) (main.getDouble("debt_reminder.interval_minutes", 15) * 60_000L); }
    public long fatigueUpdateIntervalTicks() { return main.getLong("fatigue.update_interval_ticks", 100L); }
    /** {@code fatigue.slowdown}: how many times slower than the plain rates players get tired (1.0 = 0.32.0 pace). */
    public double slowdown() { return main.getDouble("fatigue.slowdown", DEFAULT_SLOWDOWN); }
    /** Fatigue per minute of normal play: {@code fatigue.base_per_minute} divided by {@link #slowdown()}. */
    public double baseFatiguePerMinute() { return paced(main.getDouble("fatigue.base_per_minute", 0.125), slowdown()); }
    /** Sleep debt per minute: {@code fatigue.debt_per_minute} divided by {@link #slowdown()}. */
    public double debtPerMinute() { return paced(main.getDouble("fatigue.debt_per_minute", 0.0875), slowdown()); }
    public boolean excludeCreative() { return main.getBoolean("fatigue.exclude_creative", true); }
    public boolean excludeSpectator() { return main.getBoolean("fatigue.exclude_spectator", true); }
    public boolean localAfkPauseEnabled() { return main.getBoolean("fatigue.pause-afk.enabled", true); }
    public int localAfkThresholdSeconds() { return main.getInt("fatigue.pause-afk.threshold_seconds", 300); }
    public long localAfkThresholdMillis() { return localAfkThresholdSeconds() * 1000L; }
    public long dirtyFlushSeconds() { return main.getLong("fatigue.dirty_flush_seconds", 300L); }

    public List<Double> stageThresholds() { return stageThresholds(main); }

    private static List<Double> stageThresholds(ConfigurationSection config) {
        List<?> raw = config.getList("fatigue.stages", List.of(20.0, 40.0, 60.0, 80.0));
        List<Double> out = new ArrayList<>();
        for (Object value : raw) if (value instanceof Number number) out.add(number.doubleValue());
        return out;
    }

    /** {@code activity.enabled} (0.31.0): off = every activity counts as normal play, whatever the factors say. */
    public boolean activityEnabled() { return main.getBoolean("activity.enabled", true); }
    public double activity(String key, double fallback) {
        if (!activityEnabled() && !key.equals("normal")) return activity("normal", 1.0);
        return main.getDouble("activity." + key, fallback);
    }
    public long miningWindowMillis() { return main.getLong("activity.mining_window_seconds", 8L) * 1000L; }
    public long combatWindowMillis() { return main.getLong("activity.combat_window_seconds", 20L) * 1000L; }
    public long bossWindowMillis() { return main.getLong("activity.boss_window_seconds", 30L) * 1000L; }
    public List<String> bossTypes() { return main.getStringList("activity.boss_types"); }

    public long fallingAsleepMillis() { return main.getLong("sleep.falling_asleep_seconds", 10L) * 1000L; }
    public long lightSleepMillis() { return main.getLong("sleep.light_sleep_seconds", 20L) * 1000L; }
    public long deepSleepMillis() { return main.getLong("sleep.deep_sleep_seconds", 30L) * 1000L; }
    public double sleepRecoveryPerSecond() { return main.getDouble("sleep.fatigue_recovery_per_second", 1.0); }
    public double debtRecoveryPerSecond() { return main.getDouble("sleep.debt_recovery_per_second", 0.5); }
    public long qualityRecheckMillis() { return main.getLong("sleep.quality_recheck_seconds", 10L) * 1000L; }
    /**
     * {@code sleep.enabled} (0.31.0), the master switch of the plugin's sleep: off = beds behave as in vanilla, no
     * sleep sessions, no recovery from sleep, no dialog, no time acceleration, no naps and no new rested bonus. The
     * Dream Realm keeps working through {@code /dream}.
     */
    public boolean sleepEnabled() { return main.getBoolean("sleep.enabled", true); }
    public boolean cancelVanillaNightSkip() { return sleepEnabled() && main.getBoolean("sleep.cancel_vanilla_night_skip", false); }
    public double sleepQuality(String key, double fallback) { return main.getDouble("sleep.quality." + key, fallback); }
    /** {@code sleep.quality.enabled} (0.31.0): off = every sleep has the base quality (roof, light, monsters ... ignored). */
    public boolean sleepQualityEnabled() { return main.getBoolean("sleep.quality.enabled", true); }
    /** {@code sleep.quality.cozy.enabled} (0.31.0): off = furnishings add nothing and the coziness line is not shown. */
    public boolean cozyEnabled() { return sleepQualityEnabled() && main.getBoolean("sleep.quality.cozy.enabled", true); }
    /** Quality per furnishing type; 0 while coziness is switched off. */
    public double cozyPerFurnishing() { return cozyEnabled() ? sleepQuality("cozy_per_furnishing", 0.04) : 0.0; }

    /** Sleep dialog when lying down (sleep until a time, dream realm, get up). */
    public boolean sleepDialogEnabled() { return sleepEnabled() && main.getBoolean("sleep.dialog.enabled", true); }
    public boolean sleepDialogDayNaps() { return main.getBoolean("sleep.dialog.day_naps", true); }
    public boolean sleepDialogCustomTime() { return main.getBoolean("sleep.dialog.custom_time", true); }
    /** Default clock times of the wake-up presets. */
    public static final java.util.Map<String, String> PRESET_DEFAULTS = java.util.Map.of(
            "morning", "06:00", "noon", "12:00", "evening", "18:00", "night", "22:00");
    /** Clock ticks after 06:00 of a preset, or -1 when it is hidden ('' in the config). */
    public int sleepPreset(String id) {
        return at.vystorm.insomnia.sleep.WakeTimes.parseClock(main.getString("sleep.dialog.presets." + id, PRESET_DEFAULTS.getOrDefault(id, "")));
    }

    /** Time acceleration instead of the vanilla instant night skip. */
    public boolean accelerateDaytime() { return main.getBoolean("sleep.acceleration.daytime", false); }
    public boolean accelerationEnabled() { return sleepEnabled() && main.getBoolean("sleep.acceleration.enabled", true); }
    public double accelerationMinSpeed() { return main.getDouble("sleep.acceleration.min_speed", 2.0); }
    public double accelerationMaxSpeed() { return main.getDouble("sleep.acceleration.max_speed", 10.0); }
    public double accelerationCurve() { return main.getDouble("sleep.acceleration.curve", 1.0); }
    public List<String> accelerationWorlds() { return main.getStringList("sleep.acceleration.worlds"); }
    public boolean accelerationActionBar() { return main.getBoolean("sleep.acceleration.action_bar", true); }
    public boolean wakeSummary() { return sleepEnabled() && main.getBoolean("sleep.wake_summary", true); }

    public boolean stimulantsEnabled() { return main.getBoolean("stimulants.enabled", true); }
    public ConfigurationSection stimulants() { return stimulants.getConfigurationSection("stimulants"); }

    public boolean hallucinationsEnabled() { return main.getBoolean("hallucinations.enabled", true); }
    public long hallucinationCheckMillis() { return main.getLong("hallucinations.check_interval_seconds", 10L) * 1000L; }
    public double hallucinationChance(String key, double fallback) { return main.getDouble("hallucinations." + key, fallback); }
    /** {@code hallucinations.effects.<effect>} (0.31.0): false = the effect never comes, whatever its weight. */
    public boolean hallucinationEffectEnabled(String key) {
        boolean shipped = at.vystorm.insomnia.service.Effect.of(key).map(at.vystorm.insomnia.service.Effect::defaultOn).orElse(true);
        return main.getBoolean("hallucinations.effects." + key, shipped);
    }
    /**
     * {@code sounds.<id>.key|volume|pitch} (0.33.0): Minecraft's own sounds by default ({@link at.vystorm.insomnia.service.SoundCues#DEFAULTS});
     * '' is silent, an invalid key falls back to the default. The yawn still honours an own
     * {@code hallucinations.custom_yawn_sound} of 0.32.0 (the old pack key {@code vystorm:insomnia.yawn} counts as unset).
     */
    public at.vystorm.insomnia.service.SoundCues.Cue cue(String id) {
        var def = at.vystorm.insomnia.service.SoundCues.DEFAULTS.get(id);
        if (def == null) return null;
        String base = "sounds." + id + ".";
        String raw = main.getString(base + "key", null);
        if (raw == null && id.equals("yawn")) {
            String legacy = main.getString("hallucinations.custom_yawn_sound", null);
            if (legacy != null && !legacy.isBlank() && !legacy.equals(OLD_YAWN_KEY)) raw = legacy;
        }
        String key = at.vystorm.insomnia.service.SoundCues.clean(raw == null ? def.key() : raw, def.key());
        float volume = (float) Math.max(0.0, Math.min(2.0, main.getDouble(base + "volume", def.volume())));
        float pitch = (float) Math.max(0.5, Math.min(2.0, main.getDouble(base + "pitch", def.pitch())));
        return new at.vystorm.insomnia.service.SoundCues.Cue(key, volume, pitch);
    }

    /** The pack key of the yawn up to 0.32.0; no pack the plugin ships has it, so it was silent. */
    static final String OLD_YAWN_KEY = "vystorm:insomnia.yawn";

    /** {@code sounds.whispers} (0.33.0): the pool of whisper sounds; empty or unset = the vanilla default pool. */
    public List<String> whisperSounds() {
        List<String> out = new ArrayList<>();
        for (String raw : main.getStringList("sounds.whispers")) {
            String key = at.vystorm.insomnia.service.SoundCues.clean(raw, "");
            if (!key.isEmpty() && !out.contains(key)) out.add(key);
        }
        return out.isEmpty() ? at.vystorm.insomnia.service.SoundCues.WHISPERS : out;
    }
    /** {@code microsleep.unannounced} (0.33.0, default false): true = the microsleep of 0.32.0 without a warning. */
    public boolean microsleepUnannounced() { return main.getBoolean("microsleep.unannounced", false); }
    /** {@code rewards.second_wind.enabled} (0.33.0): the Second wind at the first Overtired of an awake cycle. */
    public boolean secondWindEnabled() { return main.getBoolean("rewards.second_wind.enabled", true); }
    public int hallucinationWeight(String key, int fallback) {
        return hallucinationEffectEnabled(key) ? main.getInt("hallucinations.weights." + key, fallback) : 0;
    }
    public long sightLossTicks() { return main.getLong("hallucinations.sight_loss_seconds", 4L) * 20L; }
    /** The yawn's key ({@link #cue} "yawn"). */
    public String yawnSound() { return cue("yawn").key(); }

    public boolean microsleepEnabled() { return main.getBoolean("microsleep.enabled", true); }
    public double microsleepMinFatigue() { return main.getDouble("microsleep.min_fatigue", 80.0); }
    public long microsleepCheckMillis() { return main.getLong("microsleep.check_interval_seconds", 10L) * 1000L; }
    public double microsleepChance() { return main.getDouble("microsleep.chance_per_check", 0.08); }
    public int microsleepMinSeconds() { return main.getInt("microsleep.duration_min_seconds", 1); }
    public int microsleepMaxSeconds() { return main.getInt("microsleep.duration_max_seconds", 4); }
    public long microsleepRecoveryGraceMillis() { return Math.clamp(main.getLong("microsleep.recovery_grace_seconds", 30L), 0L, 300L) * 1000L; }
    public long microsleepCooldownMillis() { return main.getLong("microsleep.cooldown_seconds", 120L) * 1000L; }

    public boolean mobsEnabled() { return main.getBoolean("insomnia_mobs.enabled", true); }
    public double mobMinFatigue() { return main.getDouble("insomnia_mobs.min_fatigue", 70.0); }
    public long mobCheckMillis() { return main.getLong("insomnia_mobs.check_interval_seconds", 15L) * 1000L; }
    public double mobSpawnChance() { return main.getDouble("insomnia_mobs.base_spawn_chance", 0.08); }
    public int maxMobsPerPlayer() { return main.getInt("insomnia_mobs.max_per_player", 3); }
    public int maxMobsGlobal() { return main.getInt("insomnia_mobs.max_global", 20); }
    public int mobMinDistance() { return main.getInt("insomnia_mobs.min_spawn_distance", 8); }
    public int mobMaxDistance() { return main.getInt("insomnia_mobs.max_spawn_distance", 18); }
    public long mobLifetimeMillis() { return main.getLong("insomnia_mobs.lifetime_seconds", 120L) * 1000L; }
    public int shardCapPerWindow() { return Math.clamp(main.getInt("insomnia_mobs.shards_per_window", 3), 0, 1000); }
    public long shardWindowMillis() { return Math.clamp(main.getLong("insomnia_mobs.shard_window_seconds", 900L), 1L, 86_400L) * 1000L; }
    public int shardDiminishingAfter() { return main.getInt("insomnia_mobs.shard_diminishing_after", 1); }
    public ConfigurationSection mobTiers() { return mobs.getConfigurationSection("tiers"); }

    public boolean restedEnabled() { return main.getBoolean("rested.enabled", true); }
    public long restedDurationMillis() { return main.getLong("rested.duration_minutes", 45L) * 60_000L; }
    public double restedXpMultiplier() { return main.getDouble("rested.xp_multiplier", 1.05); }
    public double restedRegenPerFiveSeconds() { return main.getDouble("rested.regeneration_per_5_seconds", 0.5); }
    public double restedHungerReduction() { return main.getDouble("rested.hunger_reduction", 0.15); }

    public boolean campfireRestEnabled() { return main.getBoolean("rest.campfire.enabled", true); }
    public int campfireRadius() { return Math.clamp(main.getInt("rest.campfire.radius", 3), 1, 8); }
    public long campfireSettleMillis() { return Math.max(0L, main.getLong("rest.campfire.settle_seconds", 5L)) * 1000L; }
    public double campfireFatiguePerSecond() { return Math.max(0.0, main.getDouble("rest.campfire.fatigue_per_second", 0.2)); }
    public double campfireMinFatigue() { return Math.clamp(main.getDouble("rest.campfire.min_fatigue", 30.0), 0.0, 100.0); }

    /** {@code menu.enabled} (0.31.0): the fatigue menu and panel, {@code /insomnia}, {@code status}, {@code history}, {@code triggers}. */
    public boolean menuEnabled() { return main.getBoolean("menu.enabled", true); }
    /** {@code admin_tools.enabled} (0.31.0): {@code /insomnia admin ...} except {@code reload}. */
    public boolean adminToolsEnabled() { return main.getBoolean("admin_tools.enabled", true); }
    /** {@code client_hud.enabled} (0.31.0): fatigue bars and stage toasts for players with the Vystorm client mod. */
    public boolean clientHudEnabled() { return main.getBoolean("client_hud.enabled", true); }
    /** {@code web_page.enabled} (0.31.0): the page in Core's web UI; read at startup only. */
    public boolean webPageEnabled() { return main.getBoolean("web_page.enabled", true); }
    /** {@code tutorial.enabled} (0.31.0): the tutorial in Core's main menu; read at startup only. */
    public boolean tutorialEnabled() { return main.getBoolean("tutorial.enabled", true); }

    /** 0.32.0: the rankings sleep:nights and sleep:dreams (need Core 0.67.0) and counting nights and dreams for them. */
    public boolean rankingsEnabled() { return main.getBoolean("rankings.enabled", true); }

    public boolean playerMenuEnabled() { return main.getBoolean("player_menu.enabled", true); }
    public boolean playerMenuShowsStage() { return main.getBoolean("player_menu.show_stage_to_players", true); }

    /** storage.* as currently in config.yml; the plugin only applies it at startup. */
    public at.vystorm.insomnia.storage.StorageSettings storage() { return at.vystorm.insomnia.storage.StorageSettings.from(main); }

    public boolean cityEnabled() { return main.getBoolean("integrations.cityclaim", true); }
    public boolean bloodMoonEnabled() { return main.getBoolean("integrations.bloodmoon", true); }

    public boolean dreamEnabled() { return main.getBoolean("dream.enabled", true); }
    public boolean dreamQuestsEnabled() { return main.getBoolean("dream.quests.enabled", true); }
    public boolean dreamCompanionsEnabled() { return main.getBoolean("dream.companions.enabled", true); }
    public List<String> dreamQuestRewards(String ending) {
        return main.getStringList("dream.quests.rewards." + ending);
    }
    public boolean daytimeBedSleepEnabled() { return sleepEnabled() && main.getBoolean("sleep.daytime.enabled", true); }
    public double dreamMinimumFatigue() { return main.getDouble("dream.entry.minimum_fatigue", 40.0); }
    public List<String> dreamAllowedWorlds() { return main.getStringList("dream.entry.allowed_worlds"); }
    public List<String> dreamBlockedRegionKinds() { return main.getStringList("dream.entry.blocked_region_kinds"); }
    public int dreamCooldownSeconds() { return main.getInt("dream.entry.cooldown_seconds", 300); }
    public long dreamMinDurationMillis() { return main.getLong("dream.duration.minimum_minutes", 5) * 60_000L; }
    public long dreamMaxDurationMillis() { return main.getLong("dream.duration.maximum_minutes", 20) * 60_000L; }
    public double dreamMaxDurationFatigue() { return main.getDouble("dream.duration.maximum_fatigue", 80.0); }
    public List<Integer> dreamWarningSeconds() { return main.getIntegerList("dream.deadline.warning_seconds"); }
    public List<String> dreamRewards(String dungeonId) { return main.getStringList("dream.loot.rewards." + dungeonId); }
    public boolean dreamWeeklyEnabled() { return main.getBoolean("dream.weekly.enabled", true); }
    public int dreamWeeklyModifierCount() { return Math.clamp(main.getInt("dream.weekly.modifiers", 2), 1, 5); }
    public List<String> dreamWeeklyRewards() { return main.getStringList("dream.weekly.reward"); }
    public List<Integer> dreamNightmareWaves() { return main.getIntegerList("dream.nightmare.wave_mobs"); }
    public String dreamWorldId() { return main.getString("dream.world.id", "insomnia:dreamweite"); }
    public String dreamWorldName() { return main.getString("dream.world.name", "InsomniaDream"); }
    public boolean dreamAmbientLight() { return main.getBoolean("dream.world.ambient_light", true); }
    // Landscape layers of the dream world (0.31.0 switches): false = 0, whatever the density says. Restart needed.
    public int dreamSkyIslandDensity() { return layer("sky_islands", main.getInt("dream.world.sky_island_density", 100)); }
    public boolean dreamDungeonsEnabled() { return main.getBoolean("dream.world.dungeons_enabled", true); }
    public int dreamNaturalObjectDensity() { return layer("natural_objects", main.getInt("dream.world.natural_object_density", 65)); }
    public int dreamNaturalAccentDensity() { return layer("natural_accents", main.getInt("dream.world.natural_accent_density", 65)); }
    public int dreamDecorationDensity() { return layer("decorations", main.getInt("dream.world.decoration_density", 100)); }
    private int layer(String name, int density) { return main.getBoolean("dream.world." + name + ".enabled", true) ? density : 0; }
    public long dreamTowerDelayMillis() { return main.getInt("dream.towers.transition_millis", 750); }
    public long dreamTowerCooldownMillis() { return main.getInt("dream.towers.cooldown_seconds", 3) * 1000L; }
    public boolean dreamTowerEffects() { return main.getBoolean("dream.towers.effects", true); }
    public long dreamWorldSeed() { return main.getLong("dream.world.seed", 510231L); }
    public String dreamPouchNamespace() { return main.getString("dream.loot.namespace", "insomnia_dreamweite"); }

    /** Binds the Core language bundle; until then {@link #message} returns the key (unit tests). */
    public void bindMessages(Messages messages) { this.texts = messages; }

    public Messages messages() { return texts; }

    /** Chat message with prefix in the viewer's language (legacy {@code §} string). */
    public String message(CommandSender viewer, String key, Object... placeholders) {
        return texts == null ? key : texts.chat(viewer, key, placeholders);
    }

    /** Language key of the answer for a feature that is off because another switch is off (0.31.1). */
    public static final String NEEDS = "feature_needs";

    /**
     * "This needs <name of the switch> (<path>), which is switched off on this server." for a command whose own switch
     * is on but which depends on the switch {@code path}; the name is the switch's label from {@code setting.<path>.label}.
     */
    public String needs(CommandSender viewer, String path) {
        String name = texts == null ? path : texts.plain(viewer, "setting." + path + ".label");
        return message(viewer, NEEDS, "switch", name, "path", path);
    }
}
