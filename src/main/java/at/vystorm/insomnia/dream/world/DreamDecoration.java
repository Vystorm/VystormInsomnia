package at.vystorm.insomnia.dream.world;

import org.bukkit.Material;

import java.util.ArrayList;
import java.util.List;

import static at.vystorm.insomnia.dream.world.DreamLayout.*;

/** Decorates the precomputed dream world: crystal outcrops, natural objects, ground cover, accents, sky vegetation and trees. Runs inside the generator's constructor, before the world is used. */
final class DreamDecoration {
    private final DreamWorldGenerator g;

    DreamDecoration(DreamWorldGenerator g) { this.g = g; }

    void decorate(int side) {
        // Ground cover follows biome and broad vegetation patches, with open meadows between woods.
        for (int x = -DreamWorldGenerator.LIMIT; x <= DreamWorldGenerator.LIMIT; x++) for (int z = -DreamWorldGenerator.LIMIT; z <= DreamWorldGenerator.LIMIT; z++) {
            int i = DreamWorldGenerator.index(x, z), y = g.tops[i];
            if (y == 0 || g.steep[i] || DreamWorldGenerator.reservedExpanded(x, z, 3) || g.density == 0) continue;
            double meadow = g.wave(x, z, 10) + .6 * g.wave(x, z, 23);
            int pick = Math.floorMod(g.hash(x, z, 44), 100);
            if (pick >= g.density * .72 || g.biomes[i] == 2 || g.biomes[i] == 4 || meadow < -.15) continue;
            g.put(side, x, y, z, meadow > .5 ? Material.MOSS_BLOCK : Material.GRASS_BLOCK);
            if (pick < g.density * .44) g.put(side, x, y + 1, z, meadow > .45 ? pick % 4 == 0 ? Material.PINK_TULIP : Material.SHORT_GRASS : pick % 8 == 0 ? Material.DANDELION : Material.SHORT_GRASS);
        }
        // Deterministic feature lattice avoids unbounded placement attempts and chunk seams.
        for (int x = -226; x <= 226; x += 14) for (int z = -226; z <= 226; z += 14) {
            int px = x + Math.floorMod(g.hash(x, z, 1), 7), pz = z + Math.floorMod(g.hash(x, z, 2), 7);
            if (!DreamWorldGenerator.inside(px, pz) || g.tops[DreamWorldGenerator.index(px, pz)] == 0 || Math.floorMod(g.hash(x, z, 3), 100) >= g.density) continue;
            if (DreamWorldGenerator.reservedExpanded(px, pz, 6) || g.wave(px, pz, 24) < -.15) continue;
            boolean safe = true;
            int y = g.tops[DreamWorldGenerator.index(px, pz)];
            for (int dx = -4; dx <= 4; dx++) for (int dz = -4; dz <= 4; dz++) if (g.tops[DreamWorldGenerator.index(px + dx, pz + dz)] == 0 || Math.abs(g.tops[DreamWorldGenerator.index(px + dx, pz + dz)] - y) > 4) safe = false;
            if (!safe) continue;
            switch (g.biomes[DreamWorldGenerator.index(px, pz)]) {
                case 0 -> {
                    if (g.wave(px, pz, 42) > .18) tree(side, px, y + 1, pz, Material.CHERRY_LOG, Material.CHERRY_LEAVES);
                }
                case 1 -> tree(side, px, y + 1, pz, Material.DARK_OAK_LOG, Material.DARK_OAK_LEAVES);
                case 2 -> {
                    if (Math.floorMod(g.hash(x, z, 4), 3) == 0) crystal(side, px, y + 1, pz, Material.AMETHYST_BLOCK, 3 + Math.floorMod(g.hash(x, z, 4), 4));
                }
                case 3 -> tree(side, px, y + 1, pz, Material.BIRCH_LOG, Material.AZALEA_LEAVES);
                case 4 -> {
                    if (Math.floorMod(g.hash(x, z, 9), 3) == 0) crystal(side, px, y + 1, pz, Material.BASALT, 3);
                }
                default -> throw new IllegalStateException();
            }
        }
    }

    void crystalOutcrops(int side) {
        for (int x = -222; x <= 222; x += 9) for (int z = -222; z <= 222; z += 9) {
            int i = DreamWorldGenerator.index(x, z), biome = g.biomes[i], y = g.tops[i];
            if (y == 0 || !g.naturalLand[i] || (biome != 2 && biome != 4) || DreamWorldGenerator.reservedExpanded(x, z, 3)) continue;
            if (Math.floorMod(g.hash(x, z, 91), 100) >= g.density * (biome == 2 ? .28 : .10)) continue;
            boolean supported = true;
            for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++)
                if (g.tops[DreamWorldGenerator.index(x + dx, z + dz)] == 0) supported = false;
            if (!supported) continue;
            crystal(side, x, y + 1, z, biome == 2 ? Material.AMETHYST_BLOCK : Material.BASALT,
                    biome == 2 ? 2 + Math.floorMod(g.hash(x, z, 92), 4) : 2 + Math.floorMod(g.hash(x, z, 93), 3));
        }
    }

    /** Validate an entire generated object before writing any block; collisions never leave half an object. */
    List<DreamObjectGenerator.Feature> placeNaturalObjects() {
        var candidates = DreamObjectGenerator.generate(g.seed, g.objectDensity, new DreamObjectGenerator.Surface() {
            public int height(int x, int z, boolean upper) {
                return upper ? g.sky.surfaceY(x, z) : g.surfaceY(x, z);
            }
            public int biome(int x, int z) {
                return g.terrain.biomeAt(x, z);
            }
        });
        List<DreamObjectGenerator.Feature> placed = new ArrayList<>();
        for (var candidate : candidates) {
            boolean clear = !candidate.voxels().isEmpty();
            for (var v : candidate.voxels()) {
                if (!DreamWorldGenerator.inside(v.x(), v.z()) || v.y() < DreamWorldGenerator.LOW || v.y() > DreamWorldGenerator.HIGH || DreamWorldGenerator.reservedExpanded(v.x(), v.z(), 12)
                        || g.dungeonReserved[DreamWorldGenerator.index(v.x(), v.z())] || !objectReplaceable(g.blockAt(v.x(), v.y(), v.z()))) {
                            clear = false;
                            break;
                        }
            }
            if (!clear) continue;
            for (var v : candidate.voxels()) g.put(0, v.x(), v.y(), v.z(), v.material());
            placed.add(candidate);
        }
        return List.copyOf(placed);
    }

    /** Final surface dressing cannot overwrite trees, objects or supported terrain geometry. */
    void groundCover() {
        if (g.accentDensity == 0) return;
        for (int x = -244; x <= 244; x++) for (int z = -244; z <= 244; z++) {
            if (DreamWorldGenerator.reservedExpanded(x, z, 10) || g.dungeonReserved[DreamWorldGenerator.index(x, z)]) continue;
            int biome = g.terrain.biomeAt(x, z);
            dressSurface(x, z, false, biome);
            dressSurface(x, z, true, biome);
        }
    }

    private void dressSurface(int x, int z, boolean upper, int biome) {
        int top = upper ? g.sky.surfaceY(x, z) : g.surfaceY(x, z);
        if (top == Integer.MIN_VALUE || top >= DreamWorldGenerator.HIGH - 1) return;
        int slope = 0;
        for (int direction = 0; direction < 4; direction++) {
            int nx = x + (direction == 0 ? -1 : direction == 1 ? 1 : 0);
            int nz = z + (direction == 2 ? -1 : direction == 3 ? 1 : 0);
            int next = upper ? g.sky.surfaceY(nx, nz) : g.surfaceY(nx, nz);
            if (next == Integer.MIN_VALUE) return;
            slope = Math.max(slope, Math.abs(next - top));
        }
        Material above = g.blockAt(x, top + 1, z);
        if (!objectReplaceable(above)) return;
        Material ground = DreamGroundCover.ground(g.seed, x, z, biome, slope, g.accentDensity);
        // Do not exchange a planted surface for rock: existing flowers need soil.
        if (ground != null && (above == Material.AIR || above == Material.LIGHT || plantSoil(ground)))
            g.put(0, x, top, z, ground);
        Material cover = DreamGroundCover.cover(g.seed, x, z, biome, slope, g.accentDensity);
        if (cover != null && plantSoil(g.blockAt(x, top, z))) g.put(0, x, top + 1, z, cover);
    }

    private static boolean plantSoil(Material material) {
        return switch (material) {
            case GRASS_BLOCK, DIRT, COARSE_DIRT, ROOTED_DIRT, MOSS_BLOCK -> true;
            default -> false;
        };
    }

    private static boolean objectReplaceable(Material material) {
        return switch (material) {
            case AIR, LIGHT, SHORT_GRASS, TALL_GRASS, PINK_TULIP, DANDELION, RED_MUSHROOM, BROWN_MUSHROOM,
                    ALLIUM, BLUE_ORCHID, WHITE_TULIP, AZURE_BLUET -> true;
            default -> false;
        };
    }

    /** Noise masks form irregular patches and ridges; there are no placed landmark templates. */
    void naturalAccents() {
        if (g.accentDensity == 0) return;
        double threshold = .60 - g.accentDensity * .003;
        for (int x = -244; x <= 244; x++) for (int z = -244; z <= 244; z++) {
            if (DreamWorldGenerator.reservedExpanded(x, z, 10)) continue;
            int biome = g.terrain.biomeAt(x, z);
            double patch = DreamTerrain.fractal(g.seed + 811, x / 19.0, z / 19.0);
            if (patch > threshold) {
                accentSurface(x, z, g.surfaceY(x, z), biome, patch - threshold);
                accentSurface(x, z, g.sky.surfaceY(x, z), biome, patch - threshold);
            }
            int bottom = g.sky.bottomY(x, z);
            if (bottom == Integer.MIN_VALUE || (biome != 0 && biome != 1 && biome != 3)) continue;
            double roots = DreamTerrain.fractal(g.seed + 812, x / 8.0, z / 8.0);
            if (roots < threshold || Math.floorMod(g.hash(x, z, 813), 5) != 0) continue;
            int length = 2 + (int)Math.min(9, (roots - threshold) * 22);
            for (int y = bottom - 1; y >= bottom - length; y--) {
                if (y <= g.surfaceY(x, z) + 8 || g.blockAt(x, y, z) != Material.AIR) break;
                g.put(0, x, y, z, y == bottom - length ? Material.HANGING_ROOTS : Material.MANGROVE_ROOTS);
            }
        }
    }

    private void accentSurface(int x, int z, int top, int biome, double strength) {
        if (top == Integer.MIN_VALUE || top >= DreamWorldGenerator.HIGH - 12) return;
        if (biome == 2 || biome == 4) {
            // Continuous noise crests become variable mineral ridges, not repeated crystal models.
            int height = (int)Math.min(8, strength * 22);
            for (int dy = 1; dy <= height; dy++) {
                if (g.blockAt(x, top + dy, z) != Material.AIR) break;
                g.put(0, x, top + dy, z, biome == 2 ? Material.AMETHYST_BLOCK : Material.BASALT);
            }
        } else if (Math.floorMod(g.hash(x, z, 814), 100) < g.accentDensity * .55 && g.blockAt(x, top + 1, z) == Material.AIR) {
            Material flower = biome == 1 ? Material.RED_MUSHROOM
                    : biome == 3 ? (strength > .18 ? Material.ALLIUM : Material.BLUE_ORCHID)
                    : (strength > .18 ? Material.WHITE_TULIP : Material.AZURE_BLUET);
            g.put(0, x, top + 1, z, flower);
        }
    }

    /** Trees grow on supported upper surfaces; locations are seed-selected, never authored anchors. */
    void skyVegetation() {
        if (g.density == 0) return;
        for (int x = -235; x <= 235; x++) for (int z = -235; z <= 235; z++) {
            int y = g.sky.surfaceY(x, z);
            if (y == Integer.MIN_VALUE) continue;
            int biome = g.terrain.biomeAt(x, z);
            if (biome == 2 || biome == 4 || Math.floorMod(g.hash(x, z, 821), 10000) >= g.density * .13) continue;
            if (DreamTerrain.fractal(g.seed + 822, x / 28.0, z / 28.0) < -.1) continue;
            boolean supported = true;
            for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++) {
                int neighbour = g.sky.surfaceY(x + dx, z + dz);
                if (neighbour == Integer.MIN_VALUE || Math.abs(neighbour - y) > 3) supported = false;
            }
            if (!supported) continue;
            tree(0, x, y + 1, z, biome == 1 ? Material.DARK_OAK_LOG : biome == 3 ? Material.BIRCH_LOG : Material.CHERRY_LOG,
                    biome == 1 ? Material.DARK_OAK_LEAVES : biome == 3 ? Material.AZALEA_LEAVES : Material.CHERRY_LEAVES);
        }
    }

    private void tree(int side, int x, int y, int z, Material trunk, Material leaves) {
        int h = 7 + Math.floorMod(g.hash(x, z, 17), 5), spread = 4 + Math.floorMod(g.hash(x, z, 18), 3);
        int leanX = Math.floorMod(g.hash(x, z, 19), 3) - 1, leanZ = Math.floorMod(g.hash(x, z, 20), 3) - 1;
        for (int dy = 0; dy < h; dy++) {
            int xx = x + leanX * dy / 4, zz = z + leanZ * dy / 5;
            feature(side, xx, y + dy, zz, trunk);
            if (dy < 3 && h >= 10) feature(side, xx + 1, y + dy, zz, trunk);
        }
        // Short roots keep the leaning trunk attached to uneven natural ground.
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
            if (Math.abs(dx) + Math.abs(dz) > 1) continue;
            int upperGround = g.sky.surfaceY(x + dx, z + dz);
            int ground = upperGround != Integer.MIN_VALUE && upperGround < y ? upperGround : g.surfaceY(x + dx, z + dz);
            if (ground == Integer.MIN_VALUE || y - ground > 5) continue;
            for (int yy = ground + 1; yy <= y; yy++) feature(side, x + dx, yy, z + dz, trunk);
        }
        // Four individually curved limbs carry overlapping broad, flattened leaf masses.
        for (int branch = 0; branch < 4; branch++) {
            double angle = branch * Math.PI / 2 + (g.hash(x, z, 21) & 15) * .12;
            int endX = x + (int)Math.round(Math.cos(angle) * spread), endZ = z + (int)Math.round(Math.sin(angle) * spread);
            int endY = y + h - 1 + (branch % 2);
            for (int step = 0; step <= 7; step++) {
                double t = step / 7.;
                int xx = (int)Math.round(x + (endX - x) * t), zz = (int)Math.round(z + (endZ - z) * t);
                int yy = y + h - 5 + (int)Math.round(t * 4);
                feature(side, xx, yy, zz, trunk);
            }
            canopy(side, endX, endY, endZ, 4 + branch % 2, 2 + branch % 2, leaves);
        }
        canopy(side, x + leanX, y + h + 1, z + leanZ, spread, 3, leaves);
        feature(side, x + 2, y + h - 3, z, Material.SHROOMLIGHT);
    }

    private void canopy(int side, int x, int y, int z, int radius, int vertical, Material leaves) {
        for (int dx = -radius; dx <= radius; dx++) for (int dz = -radius; dz <= radius; dz++) for (int dy = -vertical; dy <= vertical; dy++) {
            double shape = (dx * dx + dz * dz) / (double)(radius * radius) + dy * dy / (double)(vertical * vertical);
            if (shape > 1.05 + .14 * g.wave(x + dx, z + dz, 4)) continue;
            int xx = x + dx, zz = z + dz, yy = y + dy;
            if (!DreamWorldGenerator.inside(xx, zz) || yy < DreamWorldGenerator.LOW || yy > DreamWorldGenerator.HIGH) continue;
            Material existing = g.upright(side, DreamWorldGenerator.index(xx, zz), yy);
            if (existing.name().endsWith("_LOG")) continue;
            feature(side, xx, yy, zz, leaves);
        }
    }

    private void feature(int side, int x, int y, int z, Material material) {
        // Low limbs never obstruct the small arrival clearing.
        if (!DreamWorldGenerator.inside(x, z) || g.dungeonReserved[DreamWorldGenerator.index(x, z)] || y <= g.surfaceY(x, z) || g.sky.solid(x, y, z) || (DreamWorldGenerator.reserved(x, z) && y <= g.surfaceY(x, z) + 4)) return;
        g.put(side, x, y, z, material);
    }

    private void crystal(int side, int x, int y, int z, Material material, int height) {
        // Low asymmetric mineral clusters, not repeated obelisks or lantern pedestals.
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
            int h = height - (int)Math.ceil(Math.hypot(dx, dz)) + Math.floorMod(g.hash(x + dx, z + dz, 61), 2);
            int ground = g.surfaceY(x + dx, z + dz);
            if (ground == Integer.MIN_VALUE || Math.abs(ground + 1 - y) > 3) continue;
            for (int dy = 0; dy < h; dy++) feature(side, x + dx, ground + 1 + dy, z + dz, material);
        }
    }
}
