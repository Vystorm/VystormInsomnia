package at.vystorm.insomnia.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Pure geometry of the Afterimages (0.33.0): where a ghost block may appear and when it is gone again. A ghost block
 * is only ever sent into an AIR cell that has solid ground below, and only as a block without collision (flowers,
 * torches, a mushroom), so it never changes where a player can walk or stand. The cell lies at the edge of view, 4 to
 * 10 blocks away and at least 2.5 blocks beside the line the player looks along, so it is never on or next to the way
 * ahead.
 */
public final class AfterimageSpots {
    private AfterimageSpots() {}

    public static final double MIN_DISTANCE = 4.0;
    public static final double MAX_DISTANCE = 10.0;
    /** Placed between these angles off the look direction: the edge of a normal field of view. */
    public static final double MIN_ANGLE = 40.0;
    public static final double MAX_ANGLE = 75.0;
    /** Never closer than this to the line straight ahead. */
    public static final double MIN_SIDE_DISTANCE = 2.5;
    /** Looking at a ghost block (closer than this to the centre of view) makes it vanish. */
    public static final double LOOKED_AT_ANGLE = 25.0;
    /** Walking this close (horizontally) makes it vanish. */
    public static final double VANISH_DISTANCE = 2.5;
    public static final int MAX_DY = 2;

    /** Ground blocks on which plants appear; elsewhere torches. */
    static final Set<String> SOIL = Set.of("GRASS_BLOCK", "DIRT", "PODZOL", "COARSE_DIRT", "MOSS_BLOCK", "ROOTED_DIRT", "MYCELIUM");
    static final List<String> PLANTS = List.of("POPPY", "DANDELION", "CORNFLOWER", "OXEYE_DAISY", "AZURE_BLUET", "FERN", "BROWN_MUSHROOM");
    /** "minecraft:redstone_torch[lit=false]" reads as a torch that went out. */
    static final List<String> LIGHTS = List.of("minecraft:torch", "minecraft:redstone_torch[lit=false]", "minecraft:brown_mushroom");
    /** Blocks the plugin may send: all without collision. */
    public static final Set<String> NO_COLLISION = Set.of("minecraft:poppy", "minecraft:dandelion", "minecraft:cornflower",
            "minecraft:oxeye_daisy", "minecraft:azure_bluet", "minecraft:fern", "minecraft:brown_mushroom", "minecraft:torch",
            "minecraft:redstone_torch[lit=false]");

    /** Angle in degrees between the horizontal look direction (Minecraft yaw) and the offset (dx, dz). */
    public static double angleOff(double dx, double dz, float yaw) {
        double rad = Math.toRadians(yaw);
        double lx = -Math.sin(rad), lz = Math.cos(rad);
        double length = Math.hypot(dx, dz);
        if (length < 1e-9) return 0.0;
        double cos = (dx * lx + dz * lz) / length;
        return Math.toDegrees(Math.acos(Math.max(-1.0, Math.min(1.0, cos))));
    }

    /** Horizontal distance of the offset from the line straight ahead (negative half counts by plain distance). */
    public static double sideDistance(double dx, double dz, float yaw) {
        double rad = Math.toRadians(yaw);
        double lx = -Math.sin(rad), lz = Math.cos(rad);
        double along = dx * lx + dz * lz;
        if (along <= 0) return Math.hypot(dx, dz);
        return Math.abs(dx * lz - dz * lx);
    }

    /**
     * True when the cell at block offset (dx, dy, dz) from the player's feet block may hold a ghost block: distance,
     * height, edge of view and away from the way ahead. Offsets are measured between block centres.
     */
    public static boolean placeable(int dx, int dy, int dz, float yaw) {
        double distance = Math.hypot(dx, dz);
        if (distance < MIN_DISTANCE || distance > MAX_DISTANCE || Math.abs(dy) > MAX_DY) return false;
        double angle = angleOff(dx, dz, yaw);
        return angle >= MIN_ANGLE && angle <= MAX_ANGLE && sideDistance(dx, dz, yaw) >= MIN_SIDE_DISTANCE;
    }

    /** Every offset that {@link #placeable} accepts for this look direction. */
    public static List<int[]> offsets(float yaw) {
        List<int[]> out = new ArrayList<>();
        int r = (int) Math.ceil(MAX_DISTANCE);
        for (int dx = -r; dx <= r; dx++) for (int dz = -r; dz <= r; dz++) for (int dy = -MAX_DY; dy <= MAX_DY; dy++)
            if (placeable(dx, dy, dz, yaw)) out.add(new int[] {dx, dy, dz});
        return out;
    }

    /** True when the cell may really be used: it is air and the block below is solid ground. */
    public static boolean freeAirOnGround(boolean cellIsAir, boolean groundIsSolid) { return cellIsAir && groundIsSolid; }

    /** Angle in degrees between a 3D look vector and the direction to a point. */
    public static double angle3d(double lookX, double lookY, double lookZ, double toX, double toY, double toZ) {
        double a = Math.sqrt(lookX * lookX + lookY * lookY + lookZ * lookZ), b = Math.sqrt(toX * toX + toY * toY + toZ * toZ);
        if (a < 1e-9 || b < 1e-9) return 0.0;
        double cos = (lookX * toX + lookY * toY + lookZ * toZ) / (a * b);
        return Math.toDegrees(Math.acos(Math.max(-1.0, Math.min(1.0, cos))));
    }

    /** Vanish now: looked at, or the player came close. */
    public static boolean vanishes(double angleFromView, double horizontalDistance) {
        return angleFromView < LOOKED_AT_ANGLE || horizontalDistance < VANISH_DISTANCE;
    }

    /** The block data string for a ghost block on this ground ({@code roll} in [0, 1)). */
    public static String blockFor(String ground, double roll) {
        if (ground != null && SOIL.contains(ground)) {
            String plant = PLANTS.get(index(roll, PLANTS.size()));
            return "minecraft:" + plant.toLowerCase(java.util.Locale.ROOT);
        }
        return LIGHTS.get(index(roll, LIGHTS.size()));
    }

    private static int index(double roll, int size) { return Math.max(0, Math.min(size - 1, (int) (roll * size))); }
}
