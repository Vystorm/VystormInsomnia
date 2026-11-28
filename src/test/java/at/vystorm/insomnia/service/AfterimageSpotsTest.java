package at.vystorm.insomnia.service;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

/** Where Afterimages may appear (pure geometry): never on the way ahead, never with collision. */
class AfterimageSpotsTest {
    @Test void minecraftYawPointsWhereThePlayerLooks() {
        // yaw 0 looks to +z, 90 to -x, 180 to -z, -90 to +x
        assertEquals(0.0, AfterimageSpots.angleOff(0, 5, 0f), 1e-9);
        assertEquals(0.0, AfterimageSpots.angleOff(-5, 0, 90f), 1e-9);
        assertEquals(0.0, AfterimageSpots.angleOff(0, -5, 180f), 1e-9);
        assertEquals(90.0, AfterimageSpots.angleOff(5, 0, 0f), 1e-9);
        assertEquals(180.0, AfterimageSpots.angleOff(0, -5, 0f), 1e-9);
    }

    @Test void placementTable() {
        record Row(int dx, int dy, int dz, float yaw, boolean ok, String why) {}
        for (Row row : List.of(
                new Row(0, 0, 6, 0f, false, "straight ahead"),
                new Row(1, 0, 6, 0f, false, "next to the way ahead"),
                new Row(5, 0, 5, 0f, true, "45 degrees, 7 blocks: edge of view"),
                new Row(-5, 0, 5, 0f, true, "the other side"),
                new Row(3, 0, 3, 0f, true, "4.2 blocks at 45 degrees"),
                new Row(2, 0, 2, 0f, false, "too close"),
                new Row(8, 0, 8, 0f, false, "too far"),
                new Row(6, 0, 1, 0f, false, "80 degrees: out of view"),
                new Row(0, 0, -6, 0f, false, "behind"),
                new Row(5, 3, 5, 0f, false, "too high"),
                new Row(5, -3, 5, 0f, false, "too low"),
                new Row(-6, 0, 0, 90f, false, "straight ahead at yaw 90"),
                new Row(6, 0, 0, 0f, false, "90 degrees at yaw 0"),
                new Row(-5, 0, 0, 45f, true, "45 degrees at yaw 45"))) {
            assertEquals(row.ok(), AfterimageSpots.placeable(row.dx(), row.dy(), row.dz(), row.yaw()), row.why());
        }
    }

    @Test void everyOffsetForEveryYawKeepsAwayFromTheWayAheadAndThePlayer() {
        for (float yaw = -180f; yaw < 180f; yaw += 7.5f) {
            List<int[]> offsets = AfterimageSpots.offsets(yaw);
            assertFalse(offsets.isEmpty(), "yaw " + yaw);
            for (int[] o : offsets) {
                double distance = Math.hypot(o[0], o[2]);
                assertTrue(distance >= AfterimageSpots.MIN_DISTANCE && distance <= AfterimageSpots.MAX_DISTANCE);
                assertTrue(AfterimageSpots.sideDistance(o[0], o[2], yaw) >= AfterimageSpots.MIN_SIDE_DISTANCE, "away from the line ahead");
                // not one of the eight cells around the player, nor any cell next to the line straight ahead
                assertTrue(Math.max(Math.abs(o[0]), Math.abs(o[2])) >= 2);
                double angle = AfterimageSpots.angleOff(o[0], o[2], yaw);
                assertTrue(angle >= AfterimageSpots.MIN_ANGLE && angle <= AfterimageSpots.MAX_ANGLE);
                // where it appears it does not already count as looked at
                assertFalse(AfterimageSpots.vanishes(angle, distance));
            }
        }
    }

    @Test void onlyAirOnSolidGround() {
        assertTrue(AfterimageSpots.freeAirOnGround(true, true));
        assertFalse(AfterimageSpots.freeAirOnGround(false, true), "never replaces a real block");
        assertFalse(AfterimageSpots.freeAirOnGround(true, false), "never floats or hangs over a drop");
    }

    @Test void itVanishesWhenLookedAtOrApproached() {
        assertTrue(AfterimageSpots.vanishes(10, 6));
        assertTrue(AfterimageSpots.vanishes(60, 2));
        assertFalse(AfterimageSpots.vanishes(40, 6));
        assertEquals(0.0, AfterimageSpots.angle3d(1, 0, 0, 5, 0, 0), 1e-9);
        assertEquals(90.0, AfterimageSpots.angle3d(1, 0, 0, 0, 3, 0), 1e-9);
    }

    @Test void ghostBlocksNeverHaveCollision() {
        for (double roll = 0; roll < 1.0; roll += 0.01) {
            for (String ground : new String[] {"GRASS_BLOCK", "STONE", "DEEPSLATE", "SAND", null}) {
                String block = AfterimageSpots.blockFor(ground, roll);
                assertTrue(AfterimageSpots.NO_COLLISION.contains(block), block);
            }
        }
        assertTrue(AfterimageSpots.blockFor("GRASS_BLOCK", 0.0).equals("minecraft:poppy"));
        assertTrue(AfterimageSpots.blockFor("STONE", 0.0).equals("minecraft:torch"));
    }
}
