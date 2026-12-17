package at.vystorm.insomnia.storage;

import at.vystorm.insomnia.api.InsomniaStage;
import at.vystorm.insomnia.api.SleepStage;
import at.vystorm.insomnia.model.PlayerFatigueState;

import java.util.UUID;

/** The persisted part of a {@link PlayerFatigueState}, immutable so it can be handed to the storage thread. */
public record PlayerRecord(UUID uuid, double fatigue, double sleepDebt, double stimulantSuppression,
                           double stimulantCrashPending, int stimulantUses, long stimulantUntil, long awakeSince,
                           long lastSleep, long lastMicrosleep, long restedUntil) {

    public static PlayerRecord of(PlayerFatigueState state) {
        return new PlayerRecord(state.playerUuid(), state.rawFatigue(), state.sleepDebt(), state.stimulantSuppression(),
                state.stimulantCrashPending(), state.stimulantUses(), state.stimulantUntilEpochMillis(),
                state.awakeSinceEpochMillis(), state.lastSleepEpochMillis(), state.lastMicrosleepEpochMillis(),
                state.restedUntilEpochMillis());
    }

    /** Text form for Vystorm Core's hand-off section {@code fatigue} (version 1, values separated by {@code ;}). */
    public String encode() {
        return "1;" + fatigue + ";" + sleepDebt + ";" + stimulantSuppression + ";" + stimulantCrashPending + ";" + stimulantUses
                + ";" + stimulantUntil + ";" + awakeSince + ";" + lastSleep + ";" + lastMicrosleep + ";" + restedUntil;
    }

    /** @throws IllegalArgumentException for text that is not {@link #encode} version 1 */
    public static PlayerRecord decode(UUID uuid, String text) {
        String[] v = text == null ? new String[0] : text.trim().split(";");
        if (v.length != 11 || !v[0].equals("1")) throw new IllegalArgumentException("Unknown fatigue record: " + text);
        try {
            return new PlayerRecord(uuid, Double.parseDouble(v[1]), Double.parseDouble(v[2]), Double.parseDouble(v[3]),
                    Double.parseDouble(v[4]), Integer.parseInt(v[5]), Long.parseLong(v[6]), Long.parseLong(v[7]),
                    Long.parseLong(v[8]), Long.parseLong(v[9]), Long.parseLong(v[10]));
        } catch (NumberFormatException bad) { throw new IllegalArgumentException("Unknown fatigue record: " + text, bad); }
    }

    /** A clean state for {@code uuid}; used when nothing is stored yet. */
    public static PlayerFatigueState fresh(UUID uuid, long now) {
        PlayerFatigueState state = new PlayerFatigueState(uuid, now);
        state.clearDirty();
        return state;
    }

    /** Rebuilds the runtime state. Offline time never creates fatigue, so the update clock starts at {@code now}. */
    public PlayerFatigueState toState(long now) {
        PlayerFatigueState state = new PlayerFatigueState(uuid, now);
        state.fatigue(fatigue);
        state.sleepDebt(sleepDebt);
        state.stimulantSuppression(stimulantSuppression);
        state.stimulantCrashPending(stimulantCrashPending);
        state.stimulantUses(stimulantUses);
        state.stimulantUntilEpochMillis(stimulantUntil);
        state.awakeSinceEpochMillis(awakeSince);
        state.lastUpdateEpochMillis(now);
        state.lastSleepEpochMillis(lastSleep);
        state.lastMicrosleepEpochMillis(lastMicrosleep);
        state.restedUntilEpochMillis(restedUntil);
        state.sleepStage(SleepStage.AWAKE);
        state.insomniaStage(InsomniaStage.RESTED);
        state.clearDirty();
        return state;
    }
}
