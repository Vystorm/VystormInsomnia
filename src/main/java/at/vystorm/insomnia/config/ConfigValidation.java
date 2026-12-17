package at.vystorm.insomnia.config;

import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.List;

/** Checks the main configuration and lists every problem (types, ranges, finite numbers, reward specs). Any thread; pure function of the section. */
final class ConfigValidation {
    private ConfigValidation() {}

    /** Every problem in the main configuration; empty when it is usable. */
    static List<String> validate(ConfigurationSection config) { return validate(config, false); }

    static List<String> validate(ConfigurationSection config, boolean itemRegistryAvailable) {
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
        List<Double> stages = InsomniaConfig.stageThresholds(config);
        if (stages.size() != 4 || stages.get(0) < 0 || stages.get(3) > 100
                || !(stages.get(0) < stages.get(1) && stages.get(1) < stages.get(2) && stages.get(2) < stages.get(3))) {
            errors.add("fatigue.stages must contain four ascending values between 0 and 100");
        }
        atLeast(errors, config, "fatigue.update_interval_ticks", 20);
        atLeast(errors, config, "fatigue.base_per_minute", 0);
        atLeast(errors, config, "fatigue.debt_per_minute", 0);
        if (config.isSet("fatigue.slowdown") && (!isNumber(config, "fatigue.slowdown")
                || config.getDouble("fatigue.slowdown") < InsomniaConfig.MIN_SLOWDOWN || config.getDouble("fatigue.slowdown") > InsomniaConfig.MAX_SLOWDOWN))
            errors.add("fatigue.slowdown must be a number between " + format(InsomniaConfig.MIN_SLOWDOWN) + " and " + format(InsomniaConfig.MAX_SLOWDOWN));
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

    static void validateFiniteNumbers(ConfigurationSection config, String prefix, List<String> errors) {
        config.getValues(true).forEach((key, value) -> validateFiniteValue(prefix + key, value, errors));
    }

    static void validateFiniteValue(String key, Object value, List<String> errors) {
        if (value instanceof Number number && !Double.isFinite(number.doubleValue())) {
            errors.add(key + " = " + number);
        } else if (value instanceof List<?> values) {
            for (int i = 0; i < values.size(); i++) validateFiniteValue(key + "[" + i + "]", values.get(i), errors);
        } else if (value instanceof java.util.Map<?, ?> values) {
            values.forEach((name, entry) -> validateFiniteValue(key + "." + name, entry, errors));
        }
    }

    static void atLeast(List<String> errors, ConfigurationSection config, String key, double min) {
        if (!config.isSet(key)) return;
        if (!isNumber(config, key) || config.getDouble(key) < min) errors.add(key + " must be a number >= " + format(min));
    }

    static void positive(List<String> errors, ConfigurationSection config, String key) {
        if (!config.isSet(key)) return;
        if (!isNumber(config, key) || config.getDouble(key) <= 0) errors.add(key + " must be a number > 0");
    }

    static void probability(List<String> errors, ConfigurationSection config, String key) {
        if (!config.isSet(key)) return;
        double value = config.getDouble(key);
        if (!isNumber(config, key) || value < 0 || value > 1) errors.add(key + " must be between 0 and 1");
    }

    static boolean isNumber(ConfigurationSection config, String key) {
        return config.get(key) instanceof Number;
    }

    static String format(double value) {
        return value == Math.rint(value) ? Long.toString((long) value) : Double.toString(value);
    }
}
