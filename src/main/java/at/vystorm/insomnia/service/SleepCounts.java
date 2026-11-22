package at.vystorm.insomnia.service;

import Vystorm.vystorm_core.storage.VersionedStore;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.ToLongFunction;

/**
 * Nights slept and dreams per player (0.32.0, for the rankings {@code sleep:nights} and {@code sleep:dreams}), kept in
 * the Core store {@code data/sleep-counts.json} next to {@code data/fatigue.yml}. A night counts when a player sleeps in
 * a bed until fully rested, a dream when a Dream Realm visit starts. Counting starts with 0.32.0; older versions do not
 * read the file. A count only marks the store as changed; the plugin writes it with its regular flush of changed player
 * data (master task) and once more when it stops. Nothing is counted while {@code on} answers false. Server thread.
 */
public final class SleepCounts {
    public static final String FOLDER = "data";
    public static final String FILE = "sleep-counts.json";
    public static final int SCHEMA = 1;

    /** One player: last known name, nights slept, dreams. Public fields for Gson. */
    public static final class Entry {
        public String name;
        public long nights;
        public long dreams;
    }

    /** Persisted document: player UUID (string) → entry. */
    public static final class Data {
        public Map<String, Entry> players = new LinkedHashMap<>();
    }

    private final VersionedStore<Data> store;
    private final BooleanSupplier on;
    private final Data data;
    private boolean dirty;

    /** Loads the document right away. @throws RuntimeException when it is unreadable (Core keeps a backup) */
    public SleepCounts(VersionedStore<Data> store, BooleanSupplier on) {
        this.store = Objects.requireNonNull(store, "store");
        this.on = on == null ? () -> true : on;
        Data loaded = store.load();
        if (loaded == null || loaded.players == null) throw new IllegalStateException("Invalid sleep count ledger");
        loaded.players.entrySet().removeIf(e -> e.getValue() == null || !uuid(e.getKey()));
        for (Entry entry : loaded.players.values()) { entry.nights = Math.max(0, entry.nights); entry.dreams = Math.max(0, entry.dreams); }
        this.data = loaded;
    }

    private static boolean uuid(String key) {
        try { UUID.fromString(key); return true; } catch (IllegalArgumentException notAPlayer) { return false; }
    }

    /** A bed sleep that ended fully rested. */
    public void night(UUID player, String name) { if (on.getAsBoolean()) entry(player, name).nights++; }

    /** A Dream Realm visit started. */
    public void dream(UUID player, String name) { if (on.getAsBoolean()) entry(player, name).dreams++; }

    private Entry entry(UUID player, String name) {
        Entry entry = data.players.computeIfAbsent(player.toString(), id -> new Entry());
        if (name != null && !name.isBlank()) entry.name = name;
        dirty = true;
        return entry;
    }

    public long nights(UUID player) { Entry e = data.players.get(player.toString()); return e == null ? 0 : e.nights; }

    public long dreams(UUID player) { Entry e = data.players.get(player.toString()); return e == null ? 0 : e.dreams; }

    /** A ranking row: player, last known name, value. */
    public record Row(UUID player, String name, long value) {}

    public List<Row> topNights(int n) { return top(n, e -> e.nights); }

    public List<Row> topDreams(int n) { return top(n, e -> e.dreams); }

    /** Players with a value above 0, highest first (ties keep the order in which players were first counted). */
    private List<Row> top(int n, ToLongFunction<Entry> value) {
        List<Row> rows = new ArrayList<>();
        for (Map.Entry<String, Entry> e : data.players.entrySet()) {
            long v = value.applyAsLong(e.getValue());
            if (v > 0) rows.add(new Row(UUID.fromString(e.getKey()), e.getValue().name == null ? "?" : e.getValue().name, v));
        }
        rows.sort(Comparator.comparingLong(Row::value).reversed());
        return rows.size() > n ? rows.subList(0, n) : rows;
    }

    /** Writes the document when something changed since the last write; a failure keeps the changes for the next try. */
    public void flush() {
        if (!dirty) return;
        store.save(data);
        dirty = false;
    }
}
