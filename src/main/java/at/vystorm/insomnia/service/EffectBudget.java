package at.vystorm.insomnia.service;

import at.vystorm.insomnia.api.InsomniaStage;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Per-player memory of the calm rules ({@link EffectRules}), shared by every service that shows something to a tired
 * player (hallucinations and nodding off), so they all draw from one budget. Memory only; server thread.
 */
public final class EffectBudget {
    private static final class Entry {
        long lastEffectAt;
        Effect lastEffect;
        InsomniaStage lastStage;
        long calmUntil;
        long lastBusyAt;
        boolean containerOpen;
    }

    private final Map<UUID, Entry> entries = new java.util.concurrent.ConcurrentHashMap<>();

    private Entry entry(UUID id) { return entries.computeIfAbsent(id, ignored -> new Entry()); }

    /** Join or wake-up: nothing for {@link EffectRules#CALM_AFTER_JOIN_MILLIS}. */
    public void calm(UUID id, long now) { entry(id).calmUntil = now + EffectRules.CALM_AFTER_JOIN_MILLIS; }

    /** Block placed or broken, container used, typing: keeps effects away for {@link EffectRules#BUSY_MILLIS}. */
    public void busy(UUID id, long now) { entry(id).lastBusyAt = now; }

    public long lastBusyAt(UUID id) { Entry e = entries.get(id); return e == null ? 0L : e.lastBusyAt; }

    /** A container (chest, furnace, anvil ...) is open; closing it counts as busy for five more seconds. */
    public void container(UUID id, boolean open, long now) {
        Entry e = entry(id);
        e.containerOpen = open;
        e.lastBusyAt = now;
    }

    public boolean containerOpen(UUID id) { Entry e = entries.get(id); return e != null && e.containerOpen; }

    /** The full busy rule at this moment (also used by nodding off while its warning runs). */
    public boolean busyNow(UUID id, long now) {
        Entry e = entries.get(id);
        return e != null && EffectRules.busy(now, e.lastBusyAt, e.containerOpen);
    }

    public EffectRules.Verdict verdict(UUID id, long now, InsomniaStage stage, boolean containerOpen, boolean inCombat) {
        Entry e = entries.get(id);
        return EffectRules.check(new EffectRules.Moment(now, stage, e == null ? 0L : e.lastEffectAt,
                e == null ? 0L : e.calmUntil, e == null ? 0L : e.lastBusyAt, containerOpen, inCombat));
    }

    /** Spends the budget of this window. */
    public void record(UUID id, long now, Effect effect, InsomniaStage stage) {
        Entry e = entry(id);
        e.lastEffectAt = now;
        e.lastEffect = effect;
        e.lastStage = stage;
    }

    public Effect last(UUID id) { Entry e = entries.get(id); return e == null ? null : e.lastEffect; }

    /** True when no effect came yet in this stage (the first one of a stage is a soft one). */
    public boolean firstInStage(UUID id, InsomniaStage stage) {
        Entry e = entries.get(id);
        return e == null || e.lastStage != stage;
    }

    public void forget(UUID id) { entries.remove(id); }

    public void clear() { entries.clear(); }
}
