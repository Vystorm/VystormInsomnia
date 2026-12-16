package at.vystorm.insomnia.service;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Bounded personal fatigue timeline restored from player data on join. */
public final class PlayerInsightHistory {
    public static final int MAX_ENTRIES = 24;
    public record Entry(long atMillis, double fatigue, double debt, String marker) {}
    private final Map<UUID, Deque<Entry>> entries = new java.util.concurrent.ConcurrentHashMap<>();

    public void sample(UUID player, long atMillis, double fatigue, double debt) {
        Deque<Entry> history = entries.computeIfAbsent(player, ignored -> new ArrayDeque<>());
        Entry last = history.peekLast();
        if (last != null && atMillis - last.atMillis() < 60_000L) return;
        add(player, new Entry(atMillis, fatigue, debt, "sample"));
    }

    public void mark(UUID player, long atMillis, double fatigue, double debt, String marker) {
        add(player, new Entry(atMillis, fatigue, debt, marker));
    }

    private void add(UUID player, Entry entry) {
        Deque<Entry> history = entries.computeIfAbsent(player, ignored -> new ArrayDeque<>());
        history.addLast(entry);
        if (history.size() > MAX_ENTRIES || (entry.marker().equals("sample") &&
                history.stream().filter(row -> row.marker().equals("sample")).count() > 8)) {
            Entry sample = history.stream().filter(row -> row.marker().equals("sample")).findFirst().orElse(null);
            if (sample != null) history.remove(sample);
            else history.removeFirst();
        }
    }

    public List<Entry> recent(UUID player) {
        Deque<Entry> history = entries.get(player);
        return history == null ? List.of() : List.copyOf(new ArrayList<>(history));
    }

    private static final com.google.gson.Gson JSON = new com.google.gson.Gson();
    public String encode(UUID player) { return JSON.toJson(recent(player)); }

    public void restore(UUID player, String saved) {
        if (saved == null || saved.isBlank() || saved.length() > 65536) return;
        try {
            Entry[] rows = JSON.fromJson(saved, Entry[].class);
            if (rows != null) for (Entry row : rows) if (row != null && row.marker() != null) add(player, row);
        } catch (com.google.gson.JsonParseException ignored) { /* discard malformed history only */ }
    }

    public void forget(UUID player) { entries.remove(player); }
}
