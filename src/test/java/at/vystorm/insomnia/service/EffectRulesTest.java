package at.vystorm.insomnia.service;

import static org.junit.jupiter.api.Assertions.*;

import at.vystorm.insomnia.api.InsomniaStage;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** The calm rules of 0.33.0: busy filter, strangeness budget, no repeats and the pools per stage. */
class EffectRulesTest {
    private static final long NOW = 1_000_000L;

    private static EffectRules.Moment moment(InsomniaStage stage, long lastEffectAgo, long calmFor, long busyAgo, boolean container, boolean combat) {
        return new EffectRules.Moment(NOW, stage, lastEffectAgo < 0 ? 0 : NOW - lastEffectAgo, NOW + calmFor,
                busyAgo < 0 ? 0 : NOW - busyAgo, container, combat);
    }

    @Test void busyFilterTable() {
        record Row(long busyAgo, boolean container, boolean busy) {}
        for (Row row : List.of(
                new Row(-1, false, false),       // never busy
                new Row(0, false, true),         // block placed this moment
                new Row(4_999, false, true),     // typed 4.999 s ago
                new Row(5_000, false, false),    // five seconds are over
                new Row(60_000, false, false),
                new Row(-1, true, true),         // a chest is open
                new Row(60_000, true, true))) {
            assertEquals(row.busy(), EffectRules.busy(NOW, row.busyAgo() < 0 ? 0 : NOW - row.busyAgo(), row.container()), row.toString());
        }
    }

    @Test void verdictTable() {
        record Row(EffectRules.Moment moment, EffectRules.Verdict verdict) {}
        for (Row row : List.of(
                new Row(moment(InsomniaStage.RESTED, -1, -1, -1, false, false), EffectRules.Verdict.NO_STAGE),
                new Row(moment(InsomniaStage.EXHAUSTED, -1, -1, -1, false, false), EffectRules.Verdict.OK),
                new Row(moment(InsomniaStage.EXHAUSTED, -1, 30_000, -1, false, false), EffectRules.Verdict.CALM),
                new Row(moment(InsomniaStage.EXHAUSTED, -1, -1, 1_000, false, false), EffectRules.Verdict.BUSY),
                new Row(moment(InsomniaStage.EXHAUSTED, -1, -1, -1, true, false), EffectRules.Verdict.BUSY),
                new Row(moment(InsomniaStage.EXHAUSTED, -1, -1, -1, false, true), EffectRules.Verdict.COMBAT),
                new Row(moment(InsomniaStage.TIRED, 599_999, -1, -1, false, false), EffectRules.Verdict.BUDGET),
                new Row(moment(InsomniaStage.TIRED, 600_000, -1, -1, false, false), EffectRules.Verdict.OK),
                new Row(moment(InsomniaStage.EXHAUSTED, 239_999, -1, -1, false, false), EffectRules.Verdict.BUDGET),
                new Row(moment(InsomniaStage.EXHAUSTED, 240_000, -1, -1, false, false), EffectRules.Verdict.OK),
                new Row(moment(InsomniaStage.OVERMUEDET, 119_000, -1, -1, false, false), EffectRules.Verdict.BUDGET),
                new Row(moment(InsomniaStage.OVERMUEDET, 120_000, -1, -1, false, false), EffectRules.Verdict.OK),
                new Row(moment(InsomniaStage.SLEEP_DEPRIVATION, 59_000, -1, -1, false, false), EffectRules.Verdict.BUDGET),
                new Row(moment(InsomniaStage.SLEEP_DEPRIVATION, 60_000, -1, -1, false, false), EffectRules.Verdict.OK))) {
            assertEquals(row.verdict(), EffectRules.check(row.moment()), row.moment().toString());
        }
    }

    private static EffectRules.Context ctx(long idle, boolean company, boolean stimulant, boolean calm, boolean first) {
        return new EffectRules.Context(idle, company, stimulant, calm, first);
    }

    private static Set<Effect> pool(InsomniaStage stage, EffectRules.Context context) {
        Set<Effect> out = new HashSet<>();
        for (var w : EffectRules.pool(stage, context, Effect::defaultOn, Effect::defaultWeight)) out.add(w.effect());
        return out;
    }

    @Test void poolsGrowWithTheStageAndShipWithoutTheHardEffects() {
        var idle = ctx(60_000, false, false, false, false);
        assertEquals(Set.of(), pool(InsomniaStage.RESTED, idle));
        assertEquals(EnumSet.of(Effect.YAWN, Effect.HEAVY_EYELIDS), pool(InsomniaStage.TIRED, idle));
        assertEquals(EnumSet.of(Effect.YAWN, Effect.HEAVY_EYELIDS, Effect.WHISPERS, Effect.AFTERIMAGE, Effect.WATCHER, Effect.DOOR, Effect.SHADOW),
                pool(InsomniaStage.EXHAUSTED, idle));
        assertEquals(EnumSet.of(Effect.YAWN, Effect.HEAVY_EYELIDS, Effect.WHISPERS, Effect.AFTERIMAGE, Effect.WATCHER, Effect.DOOR, Effect.SHADOW,
                Effect.NODDING_OFF), pool(InsomniaStage.OVERMUEDET, idle));
        assertFalse(pool(InsomniaStage.SLEEP_DEPRIVATION, idle).contains(Effect.NODDING_OFF), "at 80+ the microsleep service runs it");
        for (InsomniaStage stage : InsomniaStage.values())
            for (Effect hard : Effect.HARD) assertFalse(pool(stage, idle).contains(hard), stage + " " + hard);
        // switched back on, a hard effect is in the pool again
        var withCreeper = EffectRules.pool(InsomniaStage.EXHAUSTED, idle, e -> e.defaultOn() || e == Effect.CREEPER, Effect::defaultWeight);
        assertTrue(withCreeper.stream().anyMatch(w -> w.effect() == Effect.CREEPER));
    }

    @Test void theFirstEffectOfAStageIsSoft() {
        Set<Effect> first = pool(InsomniaStage.OVERMUEDET, ctx(60_000, false, false, false, true));
        assertFalse(first.isEmpty());
        for (Effect effect : first) assertTrue(effect.soft(), effect.toString());
        assertFalse(first.contains(Effect.WATCHER));
        assertFalse(first.contains(Effect.NODDING_OFF));
    }

    @Test void heavyEyelidsNeedFifteenIdleSecondsAndNoCaffeine() {
        assertFalse(pool(InsomniaStage.TIRED, ctx(14_999, false, false, false, false)).contains(Effect.HEAVY_EYELIDS));
        assertTrue(pool(InsomniaStage.TIRED, ctx(15_000, false, false, false, false)).contains(Effect.HEAVY_EYELIDS));
        assertFalse(pool(InsomniaStage.TIRED, ctx(60_000, false, true, false, false)).contains(Effect.HEAVY_EYELIDS), "coffee stops it");
        assertFalse(pool(InsomniaStage.OVERMUEDET, ctx(60_000, false, true, false, false)).contains(Effect.NODDING_OFF), "coffee stops it");
    }

    @Test void calmVisualsLeaveOnlySoundsAndTheNodWarning() {
        for (Effect effect : pool(InsomniaStage.OVERMUEDET, ctx(60_000, false, false, true, false))) assertFalse(effect.visual(), effect.toString());
        assertTrue(pool(InsomniaStage.OVERMUEDET, ctx(60_000, false, false, true, false)).contains(Effect.WHISPERS));
    }

    @Test void companyHalvesWhispers() {
        int alone = weightOf(ctx(0, false, false, false, false));
        int together = weightOf(ctx(0, true, false, false, false));
        assertEquals(Effect.WHISPERS.defaultWeight(), alone);
        assertEquals(Effect.WHISPERS.defaultWeight() / 2, together);
    }

    private static int weightOf(EffectRules.Context context) {
        return EffectRules.pool(InsomniaStage.EXHAUSTED, context, Effect::defaultOn, Effect::defaultWeight).stream()
                .filter(w -> w.effect() == Effect.WHISPERS).findFirst().orElseThrow().weight();
    }

    @Test void neverTheSameEffectTwiceInARow() {
        var pool = EffectRules.pool(InsomniaStage.EXHAUSTED, ctx(60_000, false, false, false, false), Effect::defaultOn, Effect::defaultWeight);
        for (Effect last : Effect.values())
            for (int i = 0; i < 100; i++) assertNotEquals(last, EffectRules.pick(pool, last, i / 100.0));
        var onlyYawn = List.of(new EffectRules.Weighted(Effect.YAWN, 5));
        assertNull(EffectRules.pick(onlyYawn, Effect.YAWN, 0.5), "only the last one left: nothing comes");
        assertEquals(Effect.YAWN, EffectRules.pick(onlyYawn, null, 0.99));
        assertNull(EffectRules.pick(List.of(), null, 0.1));
    }

    @Test void pickFollowsTheWeights() {
        var pool = List.of(new EffectRules.Weighted(Effect.YAWN, 1), new EffectRules.Weighted(Effect.WHISPERS, 3));
        assertEquals(Effect.YAWN, EffectRules.pick(pool, null, 0.0));
        assertEquals(Effect.YAWN, EffectRules.pick(pool, null, 0.24));
        assertEquals(Effect.WHISPERS, EffectRules.pick(pool, null, 0.25));
        assertEquals(Effect.WHISPERS, EffectRules.pick(pool, null, 1.0));
    }

    @Test void theBudgetIsSharedAndRemembersTheStage() {
        var budget = new EffectBudget();
        var id = java.util.UUID.randomUUID();
        assertEquals(EffectRules.Verdict.OK, budget.verdict(id, NOW, InsomniaStage.EXHAUSTED, false, false));
        budget.calm(id, NOW);
        assertEquals(EffectRules.Verdict.CALM, budget.verdict(id, NOW + 119_999, InsomniaStage.EXHAUSTED, false, false));
        assertEquals(EffectRules.Verdict.OK, budget.verdict(id, NOW + 120_000, InsomniaStage.EXHAUSTED, false, false));
        assertTrue(budget.firstInStage(id, InsomniaStage.EXHAUSTED));
        budget.record(id, NOW + 120_000, Effect.WHISPERS, InsomniaStage.EXHAUSTED);
        assertFalse(budget.firstInStage(id, InsomniaStage.EXHAUSTED));
        assertTrue(budget.firstInStage(id, InsomniaStage.OVERMUEDET), "a new stage starts soft again");
        assertEquals(Effect.WHISPERS, budget.last(id));
        assertEquals(EffectRules.Verdict.BUDGET, budget.verdict(id, NOW + 200_000, InsomniaStage.EXHAUSTED, false, false));
        budget.container(id, true, NOW + 400_000);
        assertTrue(budget.containerOpen(id));
        assertTrue(budget.busyNow(id, NOW + 500_000), "open chest");
        budget.container(id, false, NOW + 500_000);
        assertTrue(budget.busyNow(id, NOW + 504_999), "five seconds after closing");
        assertFalse(budget.busyNow(id, NOW + 505_000));
        budget.forget(id);
        assertNull(budget.last(id));
    }

    @Test void everyEffectHasAUniqueIdAndTheHardSetIsTheOneTheOwnerApproved() {
        assertEquals(Effect.values().length, new HashSet<>(Effect.ids()).size());
        assertEquals(EnumSet.of(Effect.FOOTSTEPS, Effect.CREEPER, Effect.DARKNESS, Effect.BLINDNESS, Effect.SIGHT_LOSS), EnumSet.copyOf(Effect.HARD));
        assertEquals(Effect.WATCHER, Effect.of("WATCHER").orElseThrow());
        assertTrue(Effect.of("nope").isEmpty());
    }
}
