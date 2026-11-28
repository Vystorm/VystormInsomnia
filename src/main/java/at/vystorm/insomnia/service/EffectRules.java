package at.vystorm.insomnia.service;

import at.vystorm.insomnia.api.InsomniaStage;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;

/**
 * The calm rules of 0.33.0, pure and without a server: a "strangeness budget" of one effect per window and stage,
 * never the same effect twice in a row, nothing shortly after joining or waking, nothing while the player is busy
 * (block placed or broken, container open or used, typing in the last five seconds) and nothing in combat.
 */
public final class EffectRules {
    private EffectRules() {}

    /** Input that counts as "busy" keeps effects away this long. */
    public static final long BUSY_MILLIS = 5_000L;
    /** Nothing in the first two minutes after joining or waking. */
    public static final long CALM_AFTER_JOIN_MILLIS = 120_000L;
    /** Heavy eyelids only after standing still this long. */
    public static final long EYELIDS_IDLE_MILLIS = 15_000L;

    /** Why an effect may or may not come now. */
    public enum Verdict { OK, NO_STAGE, CALM, BUSY, COMBAT, BUDGET }

    /** What the rules need to know about one player at one moment. */
    public record Moment(long now, InsomniaStage stage, long lastEffectAt, long calmUntil, long lastBusyAt,
                         boolean containerOpen, boolean inCombat) {}

    /** At most one effect per window: Tired 10 min, Exhausted 4 min, Overtired 2 min, Sleep deprivation 1 min. */
    public static long windowMillis(InsomniaStage stage) {
        return switch (stage) {
            case RESTED -> Long.MAX_VALUE;
            case TIRED -> 600_000L;
            case EXHAUSTED -> 240_000L;
            case OVERMUEDET -> 120_000L;
            case SLEEP_DEPRIVATION -> 60_000L;
        };
    }

    public static boolean busy(long now, long lastBusyAt, boolean containerOpen) {
        return containerOpen || (lastBusyAt > 0 && now >= lastBusyAt && now - lastBusyAt < BUSY_MILLIS);
    }

    /** The first rule that stops an effect, in the order a player would name them; OK when none does. */
    public static Verdict check(Moment m) {
        if (m.stage() == InsomniaStage.RESTED) return Verdict.NO_STAGE;
        if (m.now() < m.calmUntil()) return Verdict.CALM;
        if (busy(m.now(), m.lastBusyAt(), m.containerOpen())) return Verdict.BUSY;
        if (m.inCombat()) return Verdict.COMBAT;
        if (m.lastEffectAt() > 0 && m.now() - m.lastEffectAt() < windowMillis(m.stage())) return Verdict.BUDGET;
        return Verdict.OK;
    }

    /** One pool entry with its weight. */
    public record Weighted(Effect effect, int weight) {}

    /** What else decides the pool at this moment. */
    public record Context(long idleMillis, boolean company, boolean stimulant, boolean calmVisuals, boolean firstInStage) {}

    /**
     * The effects possible now: reached their stage, switched on, weight above 0; only soft ones as the first effect of
     * a stage; heavy eyelids only after {@link #EYELIDS_IDLE_MILLIS} idle and not under caffeine; nodding off not under
     * caffeine and in the pool only at Overtired; whispers at half weight with company; no visual effects for calm visuals.
     */
    public static List<Weighted> pool(InsomniaStage stage, Context context, Predicate<Effect> enabled, ToIntFunction<Effect> weight) {
        List<Weighted> out = new ArrayList<>();
        for (Effect effect : Effect.values()) {
            if (stage.ordinal() < effect.minStage().ordinal() || !enabled.test(effect)) continue;
            if (context.firstInStage() && !effect.soft()) continue;
            if (context.calmVisuals() && effect.visual()) continue;
            if (effect == Effect.HEAVY_EYELIDS && (context.idleMillis() < EYELIDS_IDLE_MILLIS || context.stimulant())) continue;
            if (effect == Effect.NODDING_OFF && (stage != InsomniaStage.OVERMUEDET || context.stimulant())) continue;
            int w = Math.max(0, weight.applyAsInt(effect));
            if (effect == Effect.WHISPERS && context.company()) w /= 2;
            if (w > 0) out.add(new Weighted(effect, w));
        }
        return out;
    }

    /**
     * Picks by weight with {@code roll} in [0, 1), never {@code last} again: when only {@code last} is left, nothing
     * comes (null).
     */
    public static Effect pick(List<Weighted> pool, Effect last, double roll) {
        List<Weighted> candidates = pool.stream().filter(w -> w.effect() != last).toList();
        int total = candidates.stream().mapToInt(Weighted::weight).sum();
        if (total <= 0) return null;
        double target = Math.max(0.0, Math.min(0.999_999, roll)) * total;
        int sum = 0;
        for (Weighted w : candidates) {
            sum += w.weight();
            if (target < sum) return w.effect();
        }
        return candidates.getLast().effect();
    }
}
