package at.vystorm.insomnia.service;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Bookkeeping and end rules of the Watcher (0.33.0), without a server: at most one Watcher per player, every tracked
 * entity belongs to exactly one owner, and every Watcher ends (looked at for two seconds, approached, after 45 s, or
 * when its owner is gone). Anything tagged as a Watcher that is not in the book is an orphan and is removed.
 */
public final class WatcherBook {
    public static final double MIN_DISTANCE = 24.0;
    public static final double MAX_DISTANCE = 40.0;
    /** Walking this close makes it vanish. */
    public static final double APPROACH_DISTANCE = 14.0;
    /** Looking closer than this to it counts as looking at it. */
    public static final double GAZE_ANGLE = 10.0;
    public static final long GAZE_MILLIS = 2_000L;
    public static final long LIFETIME_MILLIS = 45_000L;

    public enum End { NONE, LOOKED_AT, APPROACHED, EXPIRED, OWNER_GONE }

    public record Sighting(UUID owner, UUID entity, UUID world, double x, double y, double z, long spawnedAt, long gazeMillis) {
        Sighting withGaze(long gaze) { return new Sighting(owner, entity, world, x, y, z, spawnedAt, gaze); }
    }

    private final Map<UUID, Sighting> byOwner = new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<UUID, UUID> ownerByEntity = new java.util.concurrent.ConcurrentHashMap<>();

    /** False when the owner already has one (nothing is changed). */
    public synchronized boolean add(Sighting sighting) {
        if (byOwner.containsKey(sighting.owner()) || ownerByEntity.containsKey(sighting.entity())) return false;
        byOwner.put(sighting.owner(), sighting);
        ownerByEntity.put(sighting.entity(), sighting.owner());
        return true;
    }

    public synchronized Sighting of(UUID owner) { return byOwner.get(owner); }

    public synchronized boolean tracks(UUID entity) { return ownerByEntity.containsKey(entity); }

    public synchronized boolean isEmpty() { return byOwner.isEmpty(); }

    public synchronized int size() { return byOwner.size(); }

    public synchronized Collection<Sighting> all() { return List.copyOf(byOwner.values()); }

    /** Removes the owner's Watcher from both indexes; returns it (null when none). */
    public synchronized Sighting remove(UUID owner) {
        Sighting gone = byOwner.remove(owner);
        if (gone != null) ownerByEntity.remove(gone.entity());
        return gone;
    }

    public synchronized void clear() { byOwner.clear(); ownerByEntity.clear(); }

    /** Adds the time the owner looked at it (one tick of {@code elapsed} millis) or resets nothing when they look away. */
    public synchronized Sighting gaze(UUID owner, boolean lookingAt, long elapsed) {
        Sighting s = byOwner.get(owner);
        if (s == null || !lookingAt) return s;
        Sighting next = s.withGaze(s.gazeMillis() + Math.max(0L, elapsed));
        byOwner.put(owner, next);
        return next;
    }

    /** The end rule for one Watcher at this moment. */
    public static End decide(Sighting s, long now, boolean ownerPresent, double distance) {
        if (!ownerPresent) return End.OWNER_GONE;
        if (s.gazeMillis() >= GAZE_MILLIS) return End.LOOKED_AT;
        if (distance < APPROACH_DISTANCE) return End.APPROACHED;
        if (now - s.spawnedAt() >= LIFETIME_MILLIS) return End.EXPIRED;
        return End.NONE;
    }

    /** A spot this far away (horizontally) may hold a Watcher. */
    public static boolean distanceOk(double horizontal) { return horizontal >= MIN_DISTANCE && horizontal <= MAX_DISTANCE; }

    /** A Watcher stands only in the dark: block light and sky light together at most 7. */
    public static boolean darkEnough(int lightLevel) { return lightLevel <= 7; }
}
