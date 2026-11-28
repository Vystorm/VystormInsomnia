package at.vystorm.insomnia.service;

import org.bukkit.NamespacedKey;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

/**
 * One awake cycle runs from the moment a player is rested (fatigue below the first stage) until they are rested again.
 * Kept in the player's own data (persistent data container), so leaving and joining again starts no new cycle.
 * Holds the once-per-cycle marks of Second wind and of the Watcher.
 */
public final class AwakeCycle {
    private AwakeCycle() {}

    static final NamespacedKey SECOND_WIND_USED = new NamespacedKey("vystorminsomnia", "second_wind_used");
    /** Epoch millis when a running Second wind ends and its cost (+5 fatigue) is due; absent = none pending. */
    static final NamespacedKey SECOND_WIND_DUE = new NamespacedKey("vystorminsomnia", "second_wind_due");
    static final NamespacedKey WATCHER_SEEN = new NamespacedKey("vystorminsomnia", "watcher_seen_cycle");
    static final NamespacedKey WATCHER_LAST = new NamespacedKey("vystorminsomnia", "watcher_last");

    /** Below the first stage threshold the cycle ends: the marks are cleared (a pending cost stays). */
    public static void update(PersistentDataContainer pdc, double fatigue, double firstStage) {
        if (fatigue >= firstStage) return;
        if ((pdc.get(SECOND_WIND_USED, PersistentDataType.BYTE) != null)) pdc.remove(SECOND_WIND_USED);
        if ((pdc.get(WATCHER_SEEN, PersistentDataType.BYTE) != null)) pdc.remove(WATCHER_SEEN);
    }

    public static boolean secondWindUsed(PersistentDataContainer pdc) { return (pdc.get(SECOND_WIND_USED, PersistentDataType.BYTE) != null); }

    public static void markSecondWind(PersistentDataContainer pdc, long dueAt) {
        pdc.set(SECOND_WIND_USED, PersistentDataType.BYTE, (byte) 1);
        pdc.set(SECOND_WIND_DUE, PersistentDataType.LONG, dueAt);
    }

    /** Preview by an admin: the boost and its cost, but the player's cycle mark stays as it was. */
    public static void previewSecondWind(PersistentDataContainer pdc, long dueAt) {
        pdc.set(SECOND_WIND_DUE, PersistentDataType.LONG, dueAt);
    }

    /** The due time of a running Second wind, or -1. */
    public static long secondWindDue(PersistentDataContainer pdc) {
        Long due = pdc.get(SECOND_WIND_DUE, PersistentDataType.LONG);
        return due == null ? -1L : due;
    }

    public static void clearSecondWindDue(PersistentDataContainer pdc) { pdc.remove(SECOND_WIND_DUE); }

    /**
     * The Watcher is rare: once per awake cycle while Exhausted (40-59), at most once an hour from Overtired (60+).
     */
    public static boolean watcherAllowed(PersistentDataContainer pdc, boolean overtiredOrWorse, long now) {
        Long last = pdc.get(WATCHER_LAST, PersistentDataType.LONG);
        if (last != null && now >= last && now - last < 3_600_000L) return false;
        return overtiredOrWorse || !(pdc.get(WATCHER_SEEN, PersistentDataType.BYTE) != null);
    }

    public static void markWatcher(PersistentDataContainer pdc, long now) {
        pdc.set(WATCHER_SEEN, PersistentDataType.BYTE, (byte) 1);
        pdc.set(WATCHER_LAST, PersistentDataType.LONG, now);
    }
}
