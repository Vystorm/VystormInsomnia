package at.vystorm.insomnia.service;

import at.vystorm.insomnia.InsomniaFlags.Key;

import at.vystorm.insomnia.api.SleepStage;
import at.vystorm.insomnia.config.InsomniaConfig;
import at.vystorm.insomnia.event.PlayerSleepStageChangeEvent;
import at.vystorm.insomnia.model.PlayerFatigueState;
import at.vystorm.insomnia.model.SleepSession;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public final class SleepService {
    private final InsomniaConfig config;
    private final FatigueService fatigue;
    private final PersistenceService persistence;
    private final SleepQualityService quality;
    private final RestedBonusService rested;
    private final StimulantService stimulants;
    private final InsomniaMobService mobs;
    private final Map<UUID, SleepSession> sessions = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.Set<UUID> dreamSessions = java.util.concurrent.ConcurrentHashMap.newKeySet();

    public SleepService(InsomniaConfig config, FatigueService fatigue, PersistenceService persistence,
                        SleepQualityService quality, RestedBonusService rested,
                        StimulantService stimulants, InsomniaMobService mobs) {
        this.config = config;
        this.fatigue = fatigue;
        this.persistence = persistence;
        this.quality = quality;
        this.rested = rested;
        this.stimulants = stimulants;
        this.mobs = mobs;
    }

    /** Nights slept and dreams for the rankings (0.32.0); null = not counted. */
    private SleepCounts counts;

    public void counts(SleepCounts counts) { this.counts = counts; }

    /** Short sleep lines: chat, action bar or off ({@code sleep.messages}, 0.37.0); null = chat. */
    private SleepNotes notes;
    public void notes(SleepNotes notes) { this.notes = notes; }

    private void note(Player player, String key, Object... placeholders) {
        String chat = config.message(player, key, placeholders);
        if (notes == null || config.messages() == null) { player.sendMessage(chat); return; }
        notes.send(player, chat, config.messages().text(player, key, placeholders));
    }

    private final java.util.Set<UUID> wakeOnRecovery = java.util.concurrent.ConcurrentHashMap.newKeySet();
    public void cancelRecoveryWake(UUID id) { wakeOnRecovery.remove(id); }
    public boolean wakingOnRecovery(UUID id) { return wakeOnRecovery.contains(id); }
    public long remainingRecoverySeconds(UUID id, long now) {
        SleepSession session = sessions.get(id);
        if (session == null) return 0;
        long duration = config.fallingAsleepMillis() + config.lightSleepMillis() + config.deepSleepMillis();
        return Math.max(0, session.startedAt() + duration - now + 999L) / 1000L;
    }
    public void wakeWhenRested(Player player) {
        SleepSession session = sessions.get(player.getUniqueId());
        if (session == null || !player.isSleeping()) return;
        if (session.completed()) player.wakeup(false);
        else wakeOnRecovery.add(player.getUniqueId());
    }

    public SleepSession bedSession(UUID id) { return dreamSessions.contains(id) ? null : sessions.get(id); }

    /** Restore elapsed recovery after Core refused a transfer and Bukkit accepted the same bed again. */
    public void resumeBed(Player player, SleepSession previous, boolean wakeFully) {
        if (previous == null || !player.isSleeping() || !config.sleepEnabled()) return;
        sessions.put(player.getUniqueId(), previous);
        fatigue.require(player.getUniqueId()).sleepStage(previous.stage());
        if (wakeFully) wakeOnRecovery.add(player.getUniqueId());
    }

    public boolean isSleeping(UUID player) { return sessions.containsKey(player); }

    public BedroomComfort.Result comfortAt(org.bukkit.Location location) { return quality.comfort(location); }

    /** "Gemütlichkeit 3/6: …, noch möglich: …" in the viewer's language. */
    public String cozyLine(org.bukkit.command.CommandSender viewer, String key, BedroomComfort.Result comfort) {
        var texts = config.messages();
        java.util.function.Function<java.util.Set<BedroomComfort.Category>, String> names = set -> set.isEmpty()
                ? (texts == null ? "-" : texts.text(viewer, "cozy.none"))
                : String.join(", ", set.stream().map(c -> texts == null ? c.name() : texts.text(viewer, "cozy." + c.name().toLowerCase(java.util.Locale.ROOT))).toList());
        return config.message(viewer, key, "count", comfort.count(), "max", BedroomComfort.Category.values().length,
                "found", names.apply(comfort.found()), "missing", names.apply(comfort.missing()),
                "bonus", Math.round((comfort.multiplier(config.cozyPerFurnishing()) - 1) * 100));
    }

    /** Starts actual-time sleep recovery for a Core-managed dream visit, without requiring vanilla isSleeping(). */
    public double qualityAt(Player player) { return quality.calculate(player); }

    public boolean startDream(Player player, long now, double bedQuality) {
        if (!fatigue.ready(player.getUniqueId()) || sessions.containsKey(player.getUniqueId())) return false;
        PlayerFatigueState state = fatigue.require(player.getUniqueId());
        SleepSession session = new SleepSession(player.getUniqueId(), now, bedQuality);
        sessions.put(player.getUniqueId(), session);
        dreamSessions.add(player.getUniqueId());
        fatigue.markHistory(player.getUniqueId(), now, "dream_sleep_started");
        SleepStage previous = state.sleepStage();
        state.sleepStage(SleepStage.FALLING_ASLEEP);
        state.lastUpdateEpochMillis(now);
        mobs.clearOwner(player.getUniqueId());
        Bukkit.getPluginManager().callEvent(new PlayerSleepStageChangeEvent(player, previous, SleepStage.FALLING_ASLEEP));
        if (counts != null) counts.dream(player.getUniqueId(), player.getName());
        return true;
    }

    public void start(Player player, long now) {
        if (!config.sleepEnabled() || !fatigue.ready(player.getUniqueId())) return;
        PlayerFatigueState state = fatigue.require(player.getUniqueId());
        if (sessions.containsKey(player.getUniqueId())) return;
        SleepSession session = new SleepSession(player.getUniqueId(), now, quality.calculate(player));
        session.startValues(state.fatigue(), state.sleepDebt());
        sessions.put(player.getUniqueId(), session);
        fatigue.markHistory(player.getUniqueId(), now, "sleep_started");
        SleepStage previous = state.sleepStage();
        state.sleepStage(SleepStage.FALLING_ASLEEP);
        state.lastUpdateEpochMillis(now);
        mobs.clearOwner(player.getUniqueId());
        Bukkit.getPluginManager().callEvent(new PlayerSleepStageChangeEvent(player, previous, SleepStage.FALLING_ASLEEP));
        long seconds = remainingRecoverySeconds(player.getUniqueId(), now);
        if (config.restedEnabled() && !config.denied(Key.REST_BONUS, player)) {
            note(player, "bed_bonus", "seconds", seconds,
                    "quality", String.format(java.util.Locale.ROOT, "%.2f", session.qualityMultiplier()),
                    "minutes", config.restedDurationMillis() / 60_000L, "xp", config.restedXpMultiplier());
        } else note(player, "bed_rest", "seconds", seconds);

    }

    public void stop(Player player, boolean flush) {
        wakeOnRecovery.remove(player.getUniqueId());
        SleepSession session = sessions.remove(player.getUniqueId());
        boolean dream = dreamSessions.remove(player.getUniqueId());
        PlayerFatigueState state = fatigue.state(player.getUniqueId()).orElse(null);
        if (state == null) return;
        if (session != null && dream) {
            long now = System.currentTimeMillis();
            long elapsed = Math.max(0L, now - session.lastRecoveryAt());
            if (elapsed > 0) {
                double seconds = elapsed / 1000.0;
                state.reduceFatigue(config.sleepRecoveryPerSecond() * seconds * session.qualityMultiplier());
                state.reduceSleepDebt(config.debtRecoveryPerSecond() * seconds * session.qualityMultiplier());
                state.lastUpdateEpochMillis(now);
                fatigue.refreshStage(player.getUniqueId());
            }
        }
        if (session != null && !dream && !session.completed() && player.isOnline() && config.wakeSummary()) {
            WakeSummary summary = WakeSummary.of(session.fatigueAtStart(), state.fatigue(), session.debtAtStart(), state.sleepDebt(),
                    System.currentTimeMillis() - session.startedAt());
            if (summary != null) player.sendMessage(config.message(player, "sleep_summary",
                    "seconds", summary.seconds(), "fatigue_before", summary.fatigueBefore(), "fatigue_after", summary.fatigueAfter(),
                    "debt_before", summary.debtBefore(), "debt_after", summary.debtAfter()));
        }
        SleepStage previous = state.sleepStage();
        state.sleepStage(SleepStage.AWAKE);
        state.lastUpdateEpochMillis(System.currentTimeMillis());
        if (session != null && previous != SleepStage.AWAKE) {
            Bukkit.getPluginManager().callEvent(new PlayerSleepStageChangeEvent(player, previous, SleepStage.AWAKE));
        }
        if (flush) persistence.save(state, true);
    }

    /**
     * Once a second for every sleeper. Folia (2026-12): the sleep quality reads the blocks and mobs around the bed, so
     * each sleeper's part runs on his own thread ({@link at.vystorm.insomnia.Threads#on}); on Paper it runs at once on
     * the main thread, in the same order as before. A player who has left is cleaned up here without world reads.
     */
    public void tick(long now) {
        for (SleepSession session : sessions.values().toArray(SleepSession[]::new)) {
            Player player = Bukkit.getPlayer(session.playerUuid());
            if (player == null || !player.isOnline()) {
                if (player != null) stop(player, false);
                else sessions.remove(session.playerUuid(), session);
                continue;
            }
            at.vystorm.insomnia.Threads.on(player, () -> tick(player, session, now));
        }
    }

    /** One sleeper's second, on his thread. */
    void tick(Player player, SleepSession session, long now) {
        {
            if (sessions.get(session.playerUuid()) != session) return;   // woke up or left before his thread got to it
            boolean bedSession = !dreamSessions.contains(session.playerUuid());
            // sleep.enabled switched off at runtime: bed sessions end at once (no recovery, no rested bonus); dream visits go on.
            if (!player.isOnline() || (bedSession && (!player.isSleeping() || !config.sleepEnabled()))) {
                stop(player, false);
                return;
            }
            PlayerFatigueState state = fatigue.require(player.getUniqueId());
            if (!dreamSessions.contains(session.playerUuid()) && now - session.lastQualityCheckAt() >= config.qualityRecheckMillis()) {
                session.qualityMultiplier(quality.calculate(player));
                session.lastQualityCheckAt(now);
            }

            long elapsedRecovery = Math.max(0L, now - session.lastRecoveryAt());
            if (elapsedRecovery > 0L) {
                double seconds = elapsedRecovery / 1000.0;
                state.reduceFatigue(config.sleepRecoveryPerSecond() * seconds * session.qualityMultiplier());
                state.reduceSleepDebt(config.debtRecoveryPerSecond() * seconds * session.qualityMultiplier());
                state.lastUpdateEpochMillis(now);
                session.lastRecoveryAt(now);
                fatigue.refreshStage(player.getUniqueId());
            }

            SleepStage next = stageAt(now - session.startedAt());
            if (next != session.stage()) {
                SleepStage previous = session.stage();
                session.stage(next);
                state.sleepStage(next);
                Bukkit.getPluginManager().callEvent(new PlayerSleepStageChangeEvent(player, previous, next));
                if (next == SleepStage.DEEP_SLEEP) note(player, "sleep_deep");
            }

            if (next == SleepStage.RESTED && !session.completed()) {
                session.completed(true);
                boolean dream = dreamSessions.contains(player.getUniqueId());
                if (!dream) {
                    state.fatigue(0.0);
                    state.sleepDebt(0.0);
                    state.lastSleepEpochMillis(now);
                    state.awakeSinceEpochMillis(now);
                    AwakeCycle.clearSecondWindDue(player.getPersistentDataContainer());
                    stimulants.resetAfterDeepSleep(state);
                    fatigue.refreshStage(player.getUniqueId());
                    rested.grant(player, now);
                    if (counts != null) counts.night(player.getUniqueId(), player.getName());
                }
                fatigue.markHistory(player.getUniqueId(), now, "sleep_completed");
                persistence.save(state, true);
                if (!dream) note(player, "sleep_rested");
                if (wakeOnRecovery.remove(player.getUniqueId()) && player.isSleeping()) player.wakeup(false);
            }
        }
    }

    public void forceRest(Player player, long now) {
        PlayerFatigueState state = fatigue.require(player.getUniqueId());
        state.fatigue(0.0);
        state.sleepDebt(0.0);
        state.lastSleepEpochMillis(now);
        state.awakeSinceEpochMillis(now);
        state.lastUpdateEpochMillis(now);
        AwakeCycle.clearSecondWindDue(player.getPersistentDataContainer());
        stimulants.resetAfterDeepSleep(state);
        fatigue.refreshStage(player.getUniqueId());
        rested.grant(player, now);
        persistence.save(state, true);
    }

    public double admissionFatigue(UUID player, double current) {
        SleepSession session = sessions.get(player);
        return session != null && !dreamSessions.contains(player) ? session.fatigueAtStart() : current;
    }

    public boolean isDreamSleeping(UUID player) { return dreamSessions.contains(player); }

    private SleepStage stageAt(long elapsed) {
        long falling = config.fallingAsleepMillis();
        long light = config.lightSleepMillis();
        long deep = config.deepSleepMillis();
        if (elapsed < falling) return SleepStage.FALLING_ASLEEP;
        if (elapsed < falling + light) return SleepStage.LIGHT_SLEEP;
        if (elapsed < falling + light + deep) return SleepStage.DEEP_SLEEP;
        return SleepStage.RESTED;
    }

    public void shutdown() {
        for (UUID uuid : sessions.keySet().toArray(UUID[]::new)) {
            Player player = Bukkit.getPlayer(uuid);
            if (player != null) stop(player, false);
        }
        sessions.clear();
        dreamSessions.clear();
    }
}
