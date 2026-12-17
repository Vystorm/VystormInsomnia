package at.vystorm.insomnia.dream.world;

import org.bukkit.Material;
import org.bukkit.block.data.type.Leaves;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.generator.WorldInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static at.vystorm.insomnia.dream.world.DreamLayout.*;

/** Immutable finite world plan. No world, entity or neighbouring-chunk access during generation. */
public final class DreamWorldGenerator extends ChunkGenerator {
    /** Internal part of this class, see {@link DreamDecoration}. */
    private final DreamDecoration decorationPart = new DreamDecoration(this);
    DreamDecoration decoration() { return decorationPart; }
    public static final int FLOOR_Y = 96;
    public static final int LAYOUT_VERSION = 17;
    public static final int MIN_Y = 64, MAX_Y = 255;
    static final int LIMIT = 256, SIZE = LIMIT * 2 + 1, LOW = 64, HIGH = 255;
    static final Bounds WORLD_BOUNDS = new Bounds(-LIMIT, LIMIT, -LIMIT, LIMIT);
    private final DreamWorldPlan plan;
    final DreamTerrain terrain;
    final DreamSkyTerrain sky;
    final int skyDensity, accentDensity, objectDensity;
    private final List<DreamObjectGenerator.Feature> objects;
    private final List<DreamDungeonPlacement.Site> dungeonSites;
    private final boolean dungeonsEnabled;
    final boolean[] dungeonReserved = new boolean[SIZE * SIZE];
    private final int spawnFloor;
    final long seed;
    final int density;
    private final boolean ambientLight;
    final short[] tops = new short[SIZE * SIZE];
    private final short[] bottoms = new short[SIZE * SIZE];
    final byte[] biomes = new byte[SIZE * SIZE];
    final boolean[] naturalLand = new boolean[SIZE * SIZE];
    final boolean[] steep = new boolean[SIZE * SIZE];
    private final byte[] rockBands = new byte[SIZE * SIZE];
    /** Sparse column overlays; every column has at most HIGH-LOW+1 entries. */
    private final Material[][][] detail = new Material[1][SIZE * SIZE][];
    private final DreamLayout layout;

    public DreamWorldGenerator(long seed) {
        this(seed, 100);
    }

    public DreamWorldGenerator(long seed, int decorationDensity) {
        this(seed, decorationDensity, true);
    }

    public DreamWorldGenerator(long seed, int decorationDensity, boolean ambientLight) {
        this(seed, decorationDensity, ambientLight, 100, 65);
    }

    public DreamWorldGenerator(long seed, int decorationDensity, boolean ambientLight, int skyDensity, int accentDensity) {
        this(seed, decorationDensity, ambientLight, skyDensity, accentDensity, 65);
    }

    public DreamWorldGenerator(long seed, int decorationDensity, boolean ambientLight, int skyDensity, int accentDensity, int objectDensity) {
        this(seed, decorationDensity, ambientLight, skyDensity, accentDensity, objectDensity, true);
    }

    public DreamWorldGenerator(long seed, int decorationDensity, boolean ambientLight, int skyDensity, int accentDensity, int objectDensity, boolean dungeonsEnabled) {
        this.dungeonsEnabled = dungeonsEnabled;
        if (objectDensity < 0 || objectDensity > 100) throw new IllegalArgumentException("object density must be 0..100");
        this.objectDensity = objectDensity;
        if (skyDensity < 0 || skyDensity > 100 || accentDensity < 0 || accentDensity > 100)
            throw new IllegalArgumentException("sky/accent density must be 0..100");
        this.skyDensity = skyDensity;
        this.accentDensity = accentDensity;
        if (decorationDensity < 0 || decorationDensity > 100) throw new IllegalArgumentException("decorationDensity must be 0..100");
        this.seed = seed;
        this.density = decorationDensity;
        this.ambientLight = ambientLight;
        this.terrain = new DreamTerrain(seed);
        this.sky = new DreamSkyTerrain(seed, terrain, skyDensity);
        this.spawnFloor = terrain.surfaceY(0, 0);
        this.plan = new DreamWorldPlan(terrain);
        planTerrain();
        classifySlopes();
        dungeonSites = dungeonsEnabled ? DreamDungeonPlacement.generate(seed, new DreamDungeonPlacement.Surface() {
            public int height(int x, int z) {
                return surfaceY(x, z);
            }
            public int biome(int x, int z) {
                return terrain.biomeAt(x, z);
            }
        }) : List.of();
        reserveDungeons();
        this.layout = makeLayout();
        decoration().decorate(0);
        decoration().crystalOutcrops(0);
        decoration().naturalAccents();
        decoration().skyVegetation();
        objects = decoration().placeNaturalObjects();
        decoration().groundCover();
        if (ambientLight) illuminate(0);
        buildDungeons();
        // Only a small unobstructed arrival area; no plaza, towers or dungeon templates.
        for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++)
            for (int y = spawnFloor + 1; y <= spawnFloor + 3; y++) put(0, x, y, z, Material.AIR);
    }

    public DreamLayout layout() {
        return layout;
    }
    public boolean matchesConfiguration(long configuredSeed, int configuredDensity, boolean configuredLight) {
        return matchesConfiguration(configuredSeed, configuredDensity, configuredLight, 100, 65);
    }
    public boolean matchesConfiguration(long configuredSeed, int configuredDensity, boolean configuredLight, int configuredSky, int configuredAccents) {
        return matchesConfiguration(configuredSeed, configuredDensity, configuredLight, configuredSky, configuredAccents, 65);
    }
    public boolean matchesConfiguration(long configuredSeed, int configuredDensity, boolean configuredLight, int configuredSky, int configuredAccents, int configuredObjects) {
        return matchesConfiguration(configuredSeed, configuredDensity, configuredLight, configuredSky, configuredAccents, configuredObjects, true);
    }
    public boolean matchesConfiguration(long configuredSeed, int configuredDensity, boolean configuredLight, int configuredSky, int configuredAccents, int configuredObjects, boolean configuredDungeons) {
        return seed == configuredSeed && density == configuredDensity && ambientLight == configuredLight
                && skyDensity == configuredSky && accentDensity == configuredAccents && objectDensity == configuredObjects
                && dungeonsEnabled == configuredDungeons;
    }

    /** Optional static ambient light beneath vegetation; no entities or runtime scans. */
    private void illuminate(int side) {
        for (int x = -240; x <= 240; x += 7) for (int z = -240; z <= 240; z += 7) {
            int i = index(x, z), top = tops[i];
            if (!naturalLand[i] || top == 0 || reservedExpanded(x, z, 2)) continue;
            int y = top + 3;
            if (upright(side, i, y) == Material.AIR) put(side, x, y, z, Material.LIGHT);
        }
    }
    @Override public org.bukkit.generator.BiomeProvider getDefaultBiomeProvider(WorldInfo info) {
        // Material regions and Minecraft's grass/foliage tint must use the same climate field.
        List<org.bukkit.block.Biome> palette = List.of(org.bukkit.block.Biome.MEADOW,
                org.bukkit.block.Biome.DARK_FOREST, org.bukkit.block.Biome.STONY_PEAKS,
                org.bukkit.block.Biome.FLOWER_FOREST, org.bukkit.block.Biome.DRIPSTONE_CAVES);
        return new org.bukkit.generator.BiomeProvider() {
            @Override public org.bukkit.block.Biome getBiome(WorldInfo world, int x, int y, int z) {
                return palette.get(terrain.biomeAt(x, z));
            }
            @Override public List<org.bukkit.block.Biome> getBiomes(WorldInfo world) {
                return palette;
            }
        };
    }

    @Override public boolean shouldGenerateNoise() {
        return false;
    }
    @Override public boolean shouldGenerateSurface() {
        return false;
    }
    @Override public boolean shouldGenerateCaves() {
        return false;
    }
    @Override public boolean shouldGenerateDecorations() {
        return false;
    }
    @Override public boolean shouldGenerateStructures() {
        return false;
    }
    @Override public boolean shouldGenerateMobs() {
        return false;
    }

    @Override public void generateNoise(WorldInfo info, Random random, int chunkX, int chunkZ, ChunkData data) {
        for (int lx = 0; lx < 16; lx++) for (int lz = 0; lz < 16; lz++) {
            int x = (chunkX<<4) + lx, z = (chunkZ<<4) + lz;
            if (!inside(x, z)) continue;
            for (int y = LOW; y <= HIGH; y++) {
                Material block = upright(0, index(x, z), y);
                if (block != Material.AIR && (info == null || y >= info.getMinHeight() && y < info.getMaxHeight()))
                    writeBlock(data, lx, y, lz, block, x, z);
            }
        }
    }

    /** Deterministic single-world voxel query. No mirrored or offset representation. */
    public Material blockAt(int x, int y, int z) {
        return inside(x, z) && y >= LOW && y <= HIGH ? upright(0, index(x, z), y) : Material.AIR;
    }

    public int surfaceY(int x, int z) {
        return inside(x, z) && tops[index(x, z)] != 0 ? tops[index(x, z)] : Integer.MIN_VALUE;
    }

    @Override public int getBaseHeight(WorldInfo info, Random random, int x, int z, org.bukkit.HeightMap heightMap) {
        for (int y = HIGH; y >= LOW; y--) if (blockAt(x, y, z) != Material.AIR) return y + 1;
        return info.getMinHeight();
    }

    Material upright(int side, int index, int y) {
        if (y < LOW || y > HIGH) return Material.AIR;
        Material[] column = detail[side][index];
        if (column != null && column[y - LOW] != null) return column[y - LOW];
        int x = index / SIZE - LIMIT, z = index % SIZE - LIMIT;
        if (sky.solid(x, y, z)) {
            int biome = terrain.biomeAt(x, z), skyTop = sky.surfaceY(x, z);
            if (y == skyTop) return switch (biome) {
                case 1 -> Material.MOSS_BLOCK;
                case 2 -> Material.CALCITE;
                case 4 -> Material.DEEPSLATE;
                default -> Material.GRASS_BLOCK;
            };
            if (y >= skyTop - 2 && biome != 2 && biome != 4) return Material.DIRT;
            return switch (biome) {
                case 1 -> Material.TUFF;
                case 4 -> Material.BLACKSTONE;
                default -> Material.CALCITE;
            };
        }
        int top = tops[index];
        if (top == 0 || y > top || y < bottoms[index]) return Material.AIR;
        if (naturalLand[index]) {
            int originalTop = terrain.surfaceY(x, z);
            int sourceY = y - (top - originalTop);
            // Preserve the 3D field, including gaps and overhangs, when blending a local landing.
            // Only the top two blocks of the small arrival clearing are reinforced.
            if (!terrain.solid(x, sourceY, z) && !(y >= top - 1 && reserved(x, z)))
                return Material.AIR;
        }
        int biome = biomes[index];
        // A narrow mottled seam softens climate boundaries without scattering whole biomes.
        if (y == top) {
            int bx = x + Math.floorMod(hash(x, z, 73), 7) - 3, bz = z + Math.floorMod(hash(x, z, 74), 7) - 3;
            if (inside(bx, bz)) biome = terrain.biomeAt(bx, bz);
        }
        if (y == top && steep[index] && !reserved(x, z)) return switch (biome) {
            case 1 -> Material.TUFF;
            case 4 -> Material.DEEPSLATE;
            default -> Material.CALCITE;
        };
        if (y == top) return switch (biome) {
            case 1 -> Material.MOSS_BLOCK;
            case 2 -> Material.CALCITE;
            case 3 -> Material.GRASS_BLOCK;
            case 4 -> Material.DEEPSLATE;
            default -> Material.GRASS_BLOCK;
        };
        if (y >= top - 1 && biome != 2 && biome != 4) return Material.DIRT;
        int band = Math.floorMod(y + rockBands[index], 13);
        if (biome == 4) return band < 3 ? Material.BLACKSTONE : Material.DEEPSLATE;
        if (biome == 1) return band < 4 ? Material.MOSSY_COBBLESTONE : Material.TUFF;
        return band < 2 ? Material.DIORITE : Material.CALCITE;
    }

    private void planTerrain() {
        for (int x = -LIMIT; x <= LIMIT; x++) for (int z = -LIMIT; z <= LIMIT; z++) {
            int naturalTop = terrain.surfaceY(x, z);
            if (naturalTop == Integer.MIN_VALUE) continue;
            int i = index(x, z), top = naturalTop;
            // Blend only the five-by-five arrival clearing into its natural shelf.
            int distance = Math.max(Math.abs(x), Math.abs(z));
            if (distance < 8) {
                int rise = Math.max(0, distance - 2);
                top = Math.max(spawnFloor - rise, Math.min(spawnFloor + rise, top));
            }
            tops[i] = (short)top;
            naturalLand[i] = true;
            bottoms[i] = (short)Math.max(LOW, terrain.bottomY(x, z) + top - naturalTop);
            biomes[i] = (byte)terrain.biomeAt(x, z);
            rockBands[i] = (byte)Math.round(3 * wave(x, z, 29) + 2 * wave(x, z, 11));
        }
    }

    private void classifySlopes() {
        int[] neighbours ={3 * SIZE, -3 * SIZE, 3, -3};
        for (int x = -LIMIT + 3; x <= LIMIT - 3; x++) for (int z = -LIMIT + 3; z <= LIMIT - 3; z++) {
            int i = index(x, z), top = tops[i];
            if (top == 0) continue;
            for (int offset : neighbours) {
                int next = tops[i + offset];
                if (next != 0 && Math.abs(next - top) >= 4) {
                    steep[i] = true;
                    break;
                }
            }
        }
    }

    private void reserveDungeons() {
        for (var site : dungeonSites) {
            Bounds b = site.plan().dungeon().bounds();
            for (int x = b.minX() - 2; x <= b.maxX() + 2; x++) for (int z = b.minZ() - 2; z <= b.maxZ() + 2; z++)
                if (inside(x, z)) dungeonReserved[index(x, z)] = true;
            for (var p : site.trail()) for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++)
                if (inside(p.x() + dx, p.z() + dz)) dungeonReserved[index(p.x() + dx, p.z() + dz)] = true;
        }
    }

    private void buildDungeons() {
        for (var site : dungeonSites) {
            var dungeon = site.plan().dungeon();
            int floor = dungeon.entry().y() - 1;
            for (var v : site.plan().voxels()) if (v.y() == floor) {
                int natural = surfaceY(v.x(), v.z());
                for (int y = Math.min(natural, floor - 3); y < floor; y++) put(0, v.x(), y, v.z(), Material.TUFF);
                for (int y = floor + 1; y <= Math.max(natural + 2, floor + 9); y++) put(0, v.x(), y, v.z(), Material.AIR);
            }
            for (var v : site.plan().voxels()) put(0, v.x(), v.y(), v.z(), v.material());
            // Natural one-block steps remain; clear only the surveyed walking line.
            for (var p : site.trail()) {
                if (!reservedExpanded(p.x(), p.z(), 10)) put(0, p.x(), p.y() - 1, p.z(), Material.ROOTED_DIRT);
                for (int y = p.y(); y <= p.y() + 2; y++) put(0, p.x(), y, p.z(), Material.AIR);
            }
        }
    }
    List<DreamDungeonPlacement.Site> dungeonSites() {
        return dungeonSites;
    }



    List<DreamObjectGenerator.Feature> objects() {
        return objects;
    }







    private DreamLayout makeLayout() {
        List<BiomeArea> areas = new ArrayList<>();
        for (DreamWorldPlan.BiomeSite area : plan.biomes) {
            DreamWorldPlan.Point p = area.point();
            areas.add(new BiomeArea("biome-" + area.biome(), DreamBiome.values()[area.biome()], 0,
                    new BlockPos(p.x(), surfaceY(p.x(), p.z()) + 1, p.z()), 48));
        }
        return new DreamLayout(new BlockPos(0, spawnFloor + 1, 0), dungeonSites.stream().map(s -> s.plan().dungeon()).toList(), WORLD_BOUNDS,
                "dream-landscape-v" + LAYOUT_VERSION + "-" + Long.toUnsignedString(seed, 16) + "-d" + density + "-l" + (ambientLight ? 1 : 0) + "-s" + skyDensity + "-a" + accentDensity + "-o" + objectDensity + "-u" + (dungeonsEnabled ? 1 : 0), List.of(), areas);
    }
    void put(int side, int x, int y, int z, Material material) {
        if (!inside(x, z) || y < LOW || y > HIGH) return;
        int index = index(x, z);
        if (detail[side][index] == null) detail[side][index] = new Material[HIGH - LOW + 1];
        detail[side][index][y - LOW] = material;
    }
    private void writeBlock(ChunkData data, int x, int y, int z, Material material, int worldX, int worldZ) {
        data.setBlock(x, y, z, material);
        if (material == Material.OAK_WOOD || material == Material.DARK_OAK_WOOD || material == Material.BIRCH_WOOD) {
            if (data.getBlockData(x, y, z) instanceof org.bukkit.block.data.Orientable wood) {
                int alongX = (blockAt(worldX - 1, y, worldZ) == material ? 1 : 0) + (blockAt(worldX + 1, y, worldZ) == material ? 1 : 0);
                int alongZ = (blockAt(worldX, y, worldZ - 1) == material ? 1 : 0) + (blockAt(worldX, y, worldZ + 1) == material ? 1 : 0);
                wood.setAxis(alongX >= alongZ ? org.bukkit.Axis.X : org.bukkit.Axis.Z);
                data.setBlock(x, y, z, wood);
            }
        }
        if (material == Material.CHERRY_LEAVES || material == Material.DARK_OAK_LEAVES || material == Material.AZALEA_LEAVES) {
            if (data.getBlockData(x, y, z) instanceof Leaves leaves) {
                leaves.setPersistent(true);
                data.setBlock(x, y, z, leaves);
            }
        }
    }
    static boolean reserved(int x, int z) {
        return reservedExpanded(x, z, 0);
    }
    static boolean reservedExpanded(int x, int z, int pad) {
        return Math.abs(x) <= 2 + pad && Math.abs(z) <= 2 + pad;
    }
    double wave(int x, int z, int scale) {
        double phase = (mix(seed + scale) & 65535) / 10430.0;
        return (Math.sin(x / (double)scale + phase) + Math.cos(z / (scale * .83) - phase) + .5 * Math.sin((x + z) / (scale * .6) + phase)) / 2.5;
    }
    int hash(int x, int z, int salt) {
        return (int)mix(seed ^ ((long)x<<32) ^ (z & 0xffffffffL) ^ salt * 0x9e3779b97f4a7c15L);
    }
    static int index(int x, int z) {
        return (x + LIMIT) * SIZE + z + LIMIT;
    }
    static boolean inside(int x, int z) {
        return Math.abs((long)x) <= LIMIT && Math.abs((long)z) <= LIMIT;
    }
    private static long mix(long v) {
        v = (v ^ (v>>>33)) * 0xff51afd7ed558ccdL;
        v = (v ^ (v>>>33)) * 0xc4ceb9fe1a85ec53L;
        return v ^ (v>>>33);
    }
}
