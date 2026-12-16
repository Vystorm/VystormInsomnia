package at.vystorm.insomnia.service;

import at.vystorm.insomnia.InsomniaFlags.Key;

import at.vystorm.insomnia.api.InsomniaStage;
import at.vystorm.insomnia.config.InsomniaConfig;
import Vystorm.vystorm_core.schedule.TaskGroup;
import at.vystorm.insomnia.core.CoreBridge;
import at.vystorm.insomnia.model.PlayerFatigueState;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.SoundCategory;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Picks and shows hallucinations (0.33.0): a check every {@code hallucinations.check_interval_seconds}, a chance per
 * stage, then the calm rules ({@link EffectRules}: budget, busy, combat, calm after joining or waking, no repeats) and
 * a pool that grows with the stage ({@link Effect}). Only the tired player sees or hears anything.
 */
public final class HallucinationService {
    /** Admin preview of Second wind; not a hallucination of the pool. */
    public static final String SECOND_WIND = "second_wind";
    /** Pulses of Heavy eyelids: short enough that moving clears them, and recognisably ours. */
    static final int EYELID_TICKS = 30;


    /** What a forced (admin) effect did. */
    public enum Forced { DONE, UNKNOWN, REFUSED }

    /** A running whisper and the exact key it plays, so turning to it stops only that sound. */
    private record Whisper(UUID world, double x, double y, double z, long until, String key) {}
    private final Map<UUID, String> lastWhisper = new java.util.concurrent.ConcurrentHashMap<>();

    private final JavaPlugin plugin;
    private final InsomniaConfig config;
    private final CoreBridge core;
    private final FatigueService fatigue;
    private final SleepService sleep;
    private final Random random = new Random();
    private final Map<UUID, Long> nextCheck = new java.util.concurrent.ConcurrentHashMap<>();
    /** One entry per running sight_loss, so each one releases exactly what it hid. */
    private final Map<UUID, List<Set<UUID>>> hiddenPlayers = new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<UUID, Long> eyelidsUntil = new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<UUID, Whisper> whispers = new java.util.concurrent.ConcurrentHashMap<>();
    private final VisibilityLocks visibility;
    /** Pending sight-loss releases and eyelid pulses; closed on shutdown (visibility is restored there directly). */
    private final TaskGroup tasks;

    private EffectBudget budget = new EffectBudget();
    private ActivityService activity;
    private AfterimageService afterimages;
    private WatcherService watchers;
    private MicrosleepService microsleep;
    private SecondWindService secondWind;
    private Predicate<Player> calmVisuals = player -> false;
    private Predicate<UUID> away = id -> false;

    public HallucinationService(JavaPlugin plugin, InsomniaConfig config, CoreBridge core,
                                FatigueService fatigue, SleepService sleep, VisibilityLocks visibility) {
        this.visibility = visibility;
        this.plugin = plugin;
        this.config = config;
        this.core = core;
        this.fatigue = fatigue;
        this.sleep = sleep;
        this.tasks = core.api().tasks().of(plugin, "hallucinations");
    }

    /** Wires the 0.33.0 effects; without it (tests) only the sound and potion effects of the pool work. */
    public void connect(ActivityService activity, EffectBudget budget, AfterimageService afterimages, WatcherService watchers,
                        MicrosleepService microsleep, SecondWindService secondWind, Predicate<Player> calmVisuals, Predicate<UUID> away) {
        this.activity = activity;
        this.budget = budget;
        this.afterimages = afterimages;
        this.watchers = watchers;
        this.microsleep = microsleep;
        this.secondWind = secondWind;
        this.calmVisuals = calmVisuals;
        this.away = away;
    }

    public EffectBudget budget() { return budget; }

    public void tick(long now) {
        if (afterimages != null) afterimages.tick(now);
        if (watchers != null) watchers.tick(now);
        if (!whispers.isEmpty()) whispers.values().removeIf(w -> now >= w.until());
        if (!config.hallucinationsEnabled()) return;
        at.vystorm.insomnia.Threads.eachPlayer(player -> {
            UUID id = player.getUniqueId();
            if ((sleep != null && sleep.isSleeping(id)) || away.test(id)) return;
            long due = nextCheck.getOrDefault(id, 0L);
            if (now < due) return;
            nextCheck.put(id, now + config.hallucinationCheckMillis());
            InsomniaStage stage = fatigue.stage(id);
            double chance = switch (stage) {
                case TIRED -> config.hallucinationChance("chance_tired", 0.03);
                case EXHAUSTED -> config.hallucinationChance("chance_exhausted", 0.05);
                case OVERMUEDET -> config.hallucinationChance("chance_overmuedet", 0.18);
                case SLEEP_DEPRIVATION -> config.hallucinationChance("chance_sleep_deprivation", 0.35);
                default -> 0.0;
            };
            if (chance <= 0 || random.nextDouble() > chance) return;
            if (player.isDead()) return;
            boolean combat = activity != null && activity.inCombat(id, now);
            if (budget.verdict(id, now, stage, budget.containerOpen(id), combat) != EffectRules.Verdict.OK) return;
            Effect effect = choose(player, stage, now);
            if (effect == null || !apply(player, effect, stage, now, false)) return;
            budget.record(id, now, effect, stage);
            fatigue.markHistory(id, now, marker(effect.id(), stage, fatigue.fatigue(id), fatigue.sleepDebt(id)));
        });
    }

    /** History marker of a shown effect, read by {@code /insomnia triggers} and the panel's Hallucinations tab. */
    public static String marker(String effect, InsomniaStage stage, double fatigueValue, double debt) {
        return "hallucination:" + effect + ":" + stage.name().toLowerCase(Locale.ROOT)
                + ":fatigue=" + String.format(Locale.ROOT, "%.1f", fatigueValue)
                + ":debt=" + String.format(Locale.ROOT, "%.1f", debt);
    }

    private Effect choose(Player player, InsomniaStage stage, long now) {
        UUID id = player.getUniqueId();
        long idle = activity == null ? 0L : Math.max(0L, now - activity.lastInputAt(id));
        PlayerFatigueState state = fatigue.state(id).orElse(null);
        boolean stimulant = state != null && state.stimulantUntilEpochMillis() > now;
        var context = new EffectRules.Context(idle, company(player), stimulant, calmVisuals.test(player), budget.firstInStage(id, stage));
        List<EffectRules.Weighted> pool = new ArrayList<>(EffectRules.pool(stage, context, this::available, e -> config.hallucinationWeight(e.id(), e.defaultWeight())));
        boolean overtired = stage.ordinal() >= InsomniaStage.OVERMUEDET.ordinal();
        if (!AwakeCycle.watcherAllowed(player.getPersistentDataContainer(), overtired, now))
            pool.removeIf(w -> w.effect() == Effect.WATCHER);
        return EffectRules.pick(pool, budget.last(id), random.nextDouble());
    }

    /** Switched on, and the service behind it is there. */
    private boolean available(Effect effect) {
        if (!config.hallucinationEffectEnabled(effect.id())) return false;
        return switch (effect) {
            case AFTERIMAGE -> afterimages != null;
            case WATCHER -> watchers != null;
            case NODDING_OFF -> microsleep != null && config.microsleepEnabled();
            default -> true;
        };
    }

    /** Another player within eight blocks. */
    private static boolean company(Player player) {
        Location at = player.getLocation();
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (other.getUniqueId().equals(player.getUniqueId()) || other.getWorld() != at.getWorld()) continue;
            if (other.getLocation().distanceSquared(at) <= 64.0) return true;
        }
        return false;
    }

    /**
     * Shows one effect at once, without chance, budget or switches (admin preview, {@code /insomnia admin effect});
     * it is recorded in the player's history like any other.
     */
    public Forced force(Player player, String id) {
        long now = System.currentTimeMillis();
        String normal = id == null ? "" : id.toLowerCase(Locale.ROOT);
        InsomniaStage stage = fatigue == null ? InsomniaStage.EXHAUSTED : fatigue.stage(player.getUniqueId());
        if (normal.equals(SECOND_WIND)) {
            if (secondWind == null) return Forced.REFUSED;
            secondWind.preview(player, now);
            mark(player, SECOND_WIND, stage, now);
            return Forced.DONE;
        }
        Effect effect = Effect.of(normal).orElse(null);
        if (effect == null) return Forced.UNKNOWN;
        if (!apply(player, effect, stage, now, true)) return Forced.REFUSED;
        mark(player, effect.id(), stage, now);
        return Forced.DONE;
    }

    private void mark(Player player, String effect, InsomniaStage stage, long now) {
        if (fatigue == null) return;
        UUID id = player.getUniqueId();
        fatigue.markHistory(id, now, marker(effect, stage, fatigue.fatigue(id), fatigue.sleepDebt(id)));
    }

    /** Every id {@link #force} knows: the pool and Second wind. */
    public List<String> effects() {
        List<String> all = new ArrayList<>(Effect.ids());
        all.add(SECOND_WIND);
        return all;
    }

    /** @return false when the effect could not be shown here (no spot, already showing) */
    private boolean apply(Player player, Effect effect, InsomniaStage stage, long now, boolean preview) {
        if (config.denied(Key.HALLUCINATIONS, player)) return false;
        switch (effect) {
            case YAWN -> SoundCues.play(config.volumeFor(player), player, player.getLocation(), config.cue("yawn"), SoundCategory.PLAYERS, SoundCues.DEFAULTS.get("yawn").key());
            case HEAVY_EYELIDS -> { return eyelids(player, stage, now); }
            case WHISPERS -> whisper(player, now);
            case AFTERIMAGE -> { return afterimages != null && afterimages.show(player, now); }
            case WATCHER -> {
                if (watchers == null || !watchers.show(player, now, preview)) return false;
                if (!preview) AwakeCycle.markWatcher(player.getPersistentDataContainer(), now);
            }
            case NODDING_OFF -> {
                // the pool shows it at Overtired: warning and a one-second blink; the preview shows the full nod-off
                return microsleep != null && microsleep.warn(player, now, !preview && stage != InsomniaStage.SLEEP_DEPRIVATION);
            }
            case FOOTSTEPS -> SoundCues.play(config.volumeFor(player), player, player.getLocation(), new SoundCues.Cue("minecraft:entity.zombie.step", 0.7f, 0.75f), SoundCategory.HOSTILE, null);
            case CREEPER -> SoundCues.play(config.volumeFor(player), player, player.getLocation(), new SoundCues.Cue("minecraft:entity.creeper.primed", 0.9f, 1.0f), SoundCategory.HOSTILE, null);
            case DOOR -> SoundCues.play(config.volumeFor(player), player, player.getLocation(), new SoundCues.Cue("minecraft:block.wooden_door.close", 0.7f, 0.8f), SoundCategory.BLOCKS, null);
            case DARKNESS -> player.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, 60, 0, false, false, false));
            case BLINDNESS -> player.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 40, 0, false, false, false));
            case SHADOW -> {
                var location = player.getLocation().clone().add(
                        random.nextDouble(-2.5, 2.5), random.nextDouble(0.3, 1.8), random.nextDouble(-2.5, 2.5));
                core.particle(player, Particle.SMOKE, location, 10, null);
            }
            case SIGHT_LOSS -> hideOthersTemporarily(player);
        }
        return true;
    }

    /**
     * Heavy eyelids: one or two soft DARKNESS pulses while the player stands still; from Overtired on a yawn first.
     * Moving clears it at once ({@link #input}).
     */
    private boolean eyelids(Player player, InsomniaStage stage, long now) {
        if (player.hasPotionEffect(PotionEffectType.DARKNESS)) return false;
        UUID id = player.getUniqueId();
        long since = activity == null ? now : activity.lastInputAt(id);
        boolean yawnFirst = stage.ordinal() >= InsomniaStage.OVERMUEDET.ordinal();
        if (yawnFirst) SoundCues.play(config.volumeFor(player), player, player.getLocation(), config.cue("yawn"), SoundCategory.PLAYERS, SoundCues.DEFAULTS.get("yawn").key());
        eyelidsUntil.put(id, now + 6_000L);
        tasks.entityLater(player, yawnFirst ? 20L : 1L, () -> pulse(id, since)); // on the player's thread (Folia)
        tasks.entityLater(player, yawnFirst ? 80L : 60L, () -> pulse(id, since));
        return true;
    }

    private void pulse(UUID id, long inputBefore) {
        Player player = Bukkit.getPlayer(id);
        Long until = eyelidsUntil.get(id);
        if (player == null || until == null || System.currentTimeMillis() > until) return;
        if (activity != null && activity.lastInputAt(id) != inputBefore) { eyelidsUntil.remove(id); return; }
        long now = System.currentTimeMillis();
        // the calm rules again: the pulse comes up to four seconds after the check
        if (player.isDead() || budget.busyNow(id, now) || (activity != null && activity.inCombat(id, now))
                || (sleep != null && sleep.isSleeping(id)) || away.test(id) || config.denied(Key.HALLUCINATIONS, player)) { eyelidsUntil.remove(id); return; }
        player.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, EYELID_TICKS, 0, false, false, false));
    }

    /** Whispers: a quiet sound six to ten blocks to one side, only for this player; turning towards it stops it. */
    private void whisper(Player player, long now) {
        Location eye = player.getEyeLocation();
        Vector look = eye.getDirection().setY(0);
        if (look.lengthSquared() < 1e-6) look = new Vector(0, 0, 1);
        look.normalize();
        Vector side = new Vector(-look.getZ(), 0, look.getX()).multiply(random.nextBoolean() ? 1 : -1);
        double distance = 6.0 + random.nextDouble() * 4.0;
        Location at = eye.clone().add(side.multiply(distance)).add(look.multiply(random.nextDouble(-2.0, 1.0))).add(0, random.nextDouble(-0.5, 1.0), 0);
        float volume = (float) (0.25 + random.nextDouble() * 0.15);
        List<String> pool = config.whisperSounds();
        String key = SoundCues.pick(pool == null ? SoundCues.WHISPERS : pool, lastWhisper.get(player.getUniqueId()), random.nextDouble());
        if (key == null) return;
        // odd pitch: lower than natural, so the soul sighs and cave sounds read as voices
        var cue = new SoundCues.Cue(key, volume, (float) (0.55 + random.nextDouble() * 0.3));
        SoundCues.play(config.volumeFor(player), player, at, cue, SoundCues.WHISPER_CATEGORY, SoundCues.WHISPERS.get(0));
        lastWhisper.put(player.getUniqueId(), key);
        whispers.put(player.getUniqueId(), new Whisper(at.getWorld().getUID(), at.getX(), at.getY(), at.getZ(), now + 6_000L, key));
    }

    /**
     * Player input (a move of a block or a look change): clears Heavy eyelids at once, stops a whisper the player turned
     * to, and lets Afterimages vanish when looked at. Cheap while nothing is showing.
     */
    public void input(Player player) {
        UUID id = player.getUniqueId();
        if (!eyelidsUntil.isEmpty() && eyelidsUntil.remove(id) != null) {
            PotionEffect darkness = player.getPotionEffect(PotionEffectType.DARKNESS);
            // only a pulse of ours (at most EYELID_TICKS long), never a Warden's or shrieker's darkness
            if (darkness != null && darkness.getDuration() <= EYELID_TICKS && darkness.getAmplifier() == 0) player.removePotionEffect(PotionEffectType.DARKNESS);
        }
        if (!whispers.isEmpty()) {
            Whisper w = whispers.get(id);
            if (w != null) {
                Location eye = player.getEyeLocation();
                Vector look = eye.getDirection();
                if (eye.getWorld() == null || !eye.getWorld().getUID().equals(w.world())) whispers.remove(id);
                else if (AfterimageSpots.angle3d(look.getX(), 0, look.getZ(), w.x() - eye.getX(), 0, w.z() - eye.getZ()) < 30.0) {
                    try { player.stopSound(w.key(), SoundCues.WHISPER_CATEGORY); }
                    catch (RuntimeException refused) { /* nothing was playing under that key */ }
                    whispers.remove(id);
                }
            }
        }
        if (afterimages != null) afterimages.check(player);
    }

    private void hideOthersTemporarily(Player viewer) {
        Set<UUID> hidden = new HashSet<>();
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (other.getUniqueId().equals(viewer.getUniqueId())) continue;
            visibility.hide(viewer, other);
            hidden.add(other.getUniqueId());
        }
        hiddenPlayers.computeIfAbsent(viewer.getUniqueId(), ignored -> new ArrayList<>()).add(hidden);
        tasks.entityLater(viewer, config.sightLossTicks(), () -> release(viewer.getUniqueId(), hidden), () -> release(viewer.getUniqueId(), hidden));
    }

    /** Ends one sight_loss; an overlapping one keeps its own targets hidden until it ends. */
    void release(UUID viewerId, Set<UUID> hidden) {
        List<Set<UUID>> running = hiddenPlayers.get(viewerId);
        if (running == null || !running.removeIf(entry -> entry == hidden)) return;
        if (running.isEmpty()) hiddenPlayers.remove(viewerId);
        show(viewerId, hidden);
    }

    /** Quit, death or world change: everything this player sees ends. */
    public void restoreVisibility(UUID viewerId) {
        nextCheck.remove(viewerId);
        eyelidsUntil.remove(viewerId);
        whispers.remove(viewerId);
        lastWhisper.remove(viewerId);
        if (afterimages != null) afterimages.end(viewerId);
        if (watchers != null) watchers.end(viewerId, false);
        List<Set<UUID>> running = hiddenPlayers.remove(viewerId);
        if (running == null) return;
        for (Set<UUID> hidden : running) show(viewerId, hidden);
    }

    /** World change or death: the visual effects end, the player keeps their budget. */
    public void endVisuals(UUID viewerId) {
        eyelidsUntil.remove(viewerId);
        whispers.remove(viewerId);
        if (afterimages != null) afterimages.end(viewerId);
        if (watchers != null) watchers.end(viewerId, false);
    }

    private void show(UUID viewerId, Set<UUID> hidden) {
        Player viewer = Bukkit.getPlayer(viewerId);
        if (viewer == null) return;
        for (UUID otherId : hidden) {
            Player other = Bukkit.getPlayer(otherId);
            if (other != null) visibility.show(viewer, other);
        }
    }

    public void shutdown() {
        tasks.close();
        for (UUID viewer : hiddenPlayers.keySet().toArray(UUID[]::new)) restoreVisibility(viewer);
        if (afterimages != null) afterimages.shutdown();
        if (watchers != null) watchers.shutdown();
        hiddenPlayers.clear();
        nextCheck.clear();
        eyelidsUntil.clear();
        whispers.clear();
        budget.clear();
    }
}
