package at.vystorm.insomnia.service;

import static org.junit.jupiter.api.Assertions.*;

import at.vystorm.insomnia.testutil.FakePdc;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The Watcher's bookkeeping: one per player, always ends, nothing left in the book after an end. */
class WatcherBookTest {
    private static WatcherBook.Sighting sighting(UUID owner, UUID entity, long at) {
        return new WatcherBook.Sighting(owner, entity, UUID.randomUUID(), 0, 64, 30, at, 0);
    }

    @Test void onePerOwnerAndEveryEntityBelongsToOneOwner() {
        WatcherBook book = new WatcherBook();
        UUID alex = UUID.randomUUID(), sam = UUID.randomUUID(), stand = UUID.randomUUID();
        assertTrue(book.add(sighting(alex, stand, 0)));
        assertFalse(book.add(sighting(alex, UUID.randomUUID(), 0)), "a second Watcher for the same player");
        assertFalse(book.add(sighting(sam, stand, 0)), "the same entity for someone else");
        assertEquals(1, book.size());
        assertTrue(book.tracks(stand));
        assertEquals(stand, book.remove(alex).entity());
        assertFalse(book.tracks(stand), "both indexes cleared");
        assertNull(book.of(alex));
        assertTrue(book.isEmpty());
        assertNull(book.remove(alex), "removing twice is harmless");
    }

    @Test void gazeAddsUpOnlyWhileLooking() {
        WatcherBook book = new WatcherBook();
        UUID owner = UUID.randomUUID();
        book.add(sighting(owner, UUID.randomUUID(), 0));
        book.gaze(owner, true, 1_000);
        book.gaze(owner, false, 1_000);
        assertEquals(1_000, book.of(owner).gazeMillis());
        assertEquals(WatcherBook.End.NONE, WatcherBook.decide(book.of(owner), 2_000, true, 30));
        book.gaze(owner, true, 1_000);
        assertEquals(WatcherBook.End.LOOKED_AT, WatcherBook.decide(book.of(owner), 3_000, true, 30));
    }

    @Test void endTable() {
        var s = sighting(UUID.randomUUID(), UUID.randomUUID(), 0);
        record Row(long now, boolean present, double distance, WatcherBook.End end) {}
        for (Row row : java.util.List.of(
                new Row(1_000, true, 30, WatcherBook.End.NONE),
                new Row(1_000, false, 30, WatcherBook.End.OWNER_GONE),
                new Row(1_000, true, 13.9, WatcherBook.End.APPROACHED),
                new Row(1_000, true, 14.0, WatcherBook.End.NONE),
                new Row(44_999, true, 30, WatcherBook.End.NONE),
                new Row(45_000, true, 30, WatcherBook.End.EXPIRED))) {
            assertEquals(row.end(), WatcherBook.decide(s, row.now(), row.present(), row.distance()), row.toString());
        }
    }

    @Test void itStandsFarAndOnlyInTheDark() {
        assertFalse(WatcherBook.distanceOk(23.9));
        assertTrue(WatcherBook.distanceOk(24));
        assertTrue(WatcherBook.distanceOk(40));
        assertFalse(WatcherBook.distanceOk(40.1));
        assertTrue(WatcherBook.darkEnough(7));
        assertFalse(WatcherBook.darkEnough(8));
        assertTrue(WatcherBook.APPROACH_DISTANCE < WatcherBook.MIN_DISTANCE, "never spawns already approached");
    }

    @Test void rareOncePerAwakeCycleWhileExhaustedAndHourlyLater() {
        FakePdc pdc = new FakePdc();
        long t = 10_000_000L;
        assertTrue(AwakeCycle.watcherAllowed(pdc.container, false, t));
        AwakeCycle.markWatcher(pdc.container, t);
        assertFalse(AwakeCycle.watcherAllowed(pdc.container, false, t + 7_200_000L), "Exhausted: once per awake cycle");
        assertFalse(AwakeCycle.watcherAllowed(pdc.container, true, t + 3_599_999L), "Overtired: not within the hour");
        assertTrue(AwakeCycle.watcherAllowed(pdc.container, true, t + 3_600_000L));
        AwakeCycle.update(pdc.container, 10.0, 20.0); // slept: a new awake cycle
        assertTrue(AwakeCycle.watcherAllowed(pdc.container, false, t + 3_600_000L));
    }
}
