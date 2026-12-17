package at.vystorm.insomnia.dream;


import Vystorm.vystorm_core.worlds.*;
import at.vystorm.insomnia.dream.world.DreamLayout;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.ItemStack;

import java.nio.charset.StandardCharsets;
import java.util.*;

/** The weekly nightmare challenge: its board on disk, the week's modifiers, finished runs and the lines shown to players. Server thread only. */
final class DreamWeekly {
    private final DreamService s;

    DreamWeekly(DreamService s) { this.s = s; }

    private java.io.File weeklyFile() { return new java.io.File(s.plugin.getDataFolder(), "data/weekly-nightmare.yml"); }

    void loadWeekly() {
        if (!s.config.dreamWeeklyEnabled()) { s.weekly = null; return; }
        loadWeeklyBoard();
    }

    private void loadWeeklyBoard() {
        long week = WeeklyNightmare.week(System.currentTimeMillis());
        // a weekly file with a YAML error is copied aside first: saveWeekly() writes it again
        org.bukkit.configuration.file.YamlConfiguration yaml = at.vystorm.insomnia.config.YamlCheck.loadData(weeklyFile().toPath(), s.plugin.getLogger());
        Map<String, String> rows = new HashMap<>();
        var section = yaml.getConfigurationSection("times");
        if (section != null && yaml.getLong("week", Long.MIN_VALUE) == week) for (String id : section.getKeys(false)) rows.put(id, section.getString(id, ""));
        s.weekly = WeeklyNightmare.Board.decode(week, rows);
    }

    private void saveWeekly() {
        if (s.weekly == null) return;
        org.bukkit.configuration.file.YamlConfiguration yaml = new org.bukkit.configuration.file.YamlConfiguration();
        yaml.set("week", s.weekly.week());
        s.weekly.encode().forEach((id, value) -> yaml.set("times." + id, value));
        try {
            java.io.File file = weeklyFile();
            java.nio.file.Files.createDirectories(file.getParentFile().toPath());
            s.api.data().files().write(file.toPath(), yaml.saveToString().getBytes(StandardCharsets.UTF_8));
        } catch (Exception failure) { s.plugin.getLogger().warning("Could not save data/weekly-nightmare.yml: " + failure.getMessage()); }
    }

    /** This week's modifiers, or none while the weekly challenge is off. */
    List<WeeklyNightmare.Modifier> weeklyModifiers() {
        if (!s.config.dreamWeeklyEnabled() || s.weekly == null) return List.of();
        long week = WeeklyNightmare.week(System.currentTimeMillis());
        if (s.weekly.roll(week)) saveWeekly();
        return WeeklyNightmare.modifiers(week, s.config.dreamWorldSeed(), s.config.dreamWeeklyModifierCount());
    }

    String modifierNames(Player player, List<WeeklyNightmare.Modifier> modifiers) {
        List<String> names = new ArrayList<>();
        for (WeeklyNightmare.Modifier modifier : modifiers) names.add(s.config.messages().text(player, "weekly.modifier." + modifier.key()));
        return String.join(", ", names);
    }

    void finishWeekly(Player player, long millis) {
        if (s.weekly == null) loadWeeklyBoard();
        if (s.weekly.roll(WeeklyNightmare.week(System.currentTimeMillis()))) saveWeekly();
        boolean first = !s.weekly.cleared(player.getUniqueId());
        if (first && !queueWeekly(player)) return;
        boolean best = s.weekly.record(player.getUniqueId(), player.getName(), millis);
        saveWeekly();
        s.tell(player, best ? "weekly.record" : "weekly.cleared", "time", WeeklyNightmare.format(millis), "rank", s.weekly.rank(player.getUniqueId()), "count", s.weekly.size());
    }

    private boolean queueWeekly(Player player) {
        List<ItemStack> items = new ArrayList<>();
        for (String spec : s.config.dreamWeeklyRewards()) {
            String[] parts = spec.split(":", 2);
            Material material = Material.matchMaterial(parts[0].trim());
            int amount = parts.length == 2 ? DreamRewards.parsePositive(parts[1], 1) : 1;
            if (material != null && !material.isAir() && amount <= material.getMaxStackSize()) items.add(new ItemStack(material, amount));
        }
        if (items.isEmpty()) return true;
        s.rewards().queueReward(player, "weekly:" + s.weekly.week() + ":" + player.getUniqueId(), "weekly", null, -1,
                items.toArray(ItemStack[]::new));
        String receipt = "weekly:" + s.weekly.week() + ":" + player.getUniqueId();
        return !s.pendingRewards.containsKey(receipt) || s.quests.pending().stream().anyMatch(r -> r.receipt().equals(receipt));
    }

    public boolean hasKeep() {
        return s.generator.layout().dungeons().stream().anyMatch(d -> d.type() == DreamLayout.DungeonType.NIGHTMARE_KEEP);
    }

    public List<String> weeklyLines(Player player) {
        if (s.enabled && !s.hasKeep())
            return List.of(s.config.message(player, "site_absent"));
        if (!s.enabled || !s.config.dreamWeeklyEnabled() || s.weekly == null) return List.of(s.config.message(player, "weekly.disabled"));
        List<String> lines = new ArrayList<>();
        List<WeeklyNightmare.Modifier> modifiers = weeklyModifiers();
        long left = WeeklyNightmare.weekEnd(s.weekly.week()) - System.currentTimeMillis();
        lines.add(s.config.message(player, "weekly.header", "modifiers", modifierNames(player, modifiers), "days", left / WeeklyNightmare.DAY, "hours", left / 3_600_000L % 24));
        List<WeeklyNightmare.Entry> top = s.weekly.top(5);
        if (top.isEmpty()) lines.add(s.config.message(player, "weekly.empty"));
        for (int i = 0; i < top.size(); i++) lines.add(s.config.message(player, "weekly.row", "rank", i + 1, "player", top.get(i).name(), "time", WeeklyNightmare.format(top.get(i).millis())));
        var own = s.weekly.best(player.getUniqueId());
        if (own.isPresent()) lines.add(s.config.message(player, "weekly.own", "time", WeeklyNightmare.format(own.getAsLong()), "rank", s.weekly.rank(player.getUniqueId())));
        else lines.add(s.config.message(player, "weekly.own-none"));
        return lines;
    }
}
