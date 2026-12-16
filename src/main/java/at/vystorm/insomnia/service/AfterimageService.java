package at.vystorm.insomnia.service;

import Vystorm.vystorm_core.visual.BlockPosition;
import Vystorm.vystorm_core.visual.BlockView;
import at.vystorm.insomnia.InsomniaFlags.Key;
import at.vystorm.insomnia.config.InsomniaConfig;
import at.vystorm.insomnia.core.CoreBridge;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * Afterimages (0.33.0): one to three ghost blocks at the edge of a player's view, sent only to that player through Core's
 * per-player block view ({@code api.particle().visuals()}, plain {@code sendBlockChange}; Spigot, Paper and Paper 1.20.6).
 * They vanish when looked at, when the player comes close, after eight seconds, on quit, death and world change. Core
 * admits one block view per player; when another plugin holds it, a faint particle at the same spot is the fallback.
 * Server thread.
 */
public final class AfterimageService {
    /** Short: Core admits one block view per player, so another plugin cannot open one while an afterimage shows. */
    public static final long LIFETIME_MILLIS = 6_000L;
    private static final int MAX_BLOCKS = 3;

    private record Active(BlockView view, UUID world, List<BlockPosition> cells, long until) {}

    private final Plugin plugin;
    private final CoreBridge core;
    private final Random random = new Random();
    private final Map<UUID, Active> active = new java.util.concurrent.ConcurrentHashMap<>();

    private final InsomniaConfig config;

    public AfterimageService(Plugin plugin, CoreBridge core, InsomniaConfig config) {
        this.config = config;
        this.plugin = plugin;
        this.core = core;
    }

    public boolean active(UUID player) { return active.containsKey(player); }

    /** Sound cues by id (config {@code sounds.*}); silent until set. */
    private java.util.function.Function<String, SoundCues.Cue> cues = id -> null;

    public void cues(java.util.function.Function<String, SoundCues.Cue> cues) { this.cues = cues; }

    /** Shows ghost blocks; false when there is no free spot (or one is already showing). */
    public boolean show(Player player, long now) {
        if (active.containsKey(player.getUniqueId())) return false;
        Location feet = player.getLocation();
        World world = feet.getWorld();
        if (world == null) return false;
        List<int[]> offsets = new ArrayList<>(AfterimageSpots.offsets(feet.getYaw()));
        Collections.shuffle(offsets, random);
        int want = 1 + random.nextInt(MAX_BLOCKS);
        Map<BlockPosition, BlockData> desired = new LinkedHashMap<>();
        int bx = feet.getBlockX(), by = feet.getBlockY(), bz = feet.getBlockZ();
        int checked = 0;
        for (int[] o : offsets) {
            if (desired.size() >= want || ++checked > 160) break;
            int x = bx + o[0], y = by + o[1], z = bz + o[2];
            if (y <= world.getMinHeight() || y >= world.getMaxHeight() - 1 || !world.isChunkLoaded(x >> 4, z >> 4)) continue;
            Block cell = world.getBlockAt(x, y, z);
            Block ground = cell.getRelative(0, -1, 0);
            if (!AfterimageSpots.freeAirOnGround(cell.getType() == Material.AIR || cell.getType() == Material.CAVE_AIR,
                    core.api().compat().gameplay().isSolid(ground))) continue;
            if (!lineOfSight(player, cell)) continue;
            String data = AfterimageSpots.blockFor(ground.getType().name(), random.nextDouble());
            try { desired.put(new BlockPosition(x, y, z), Bukkit.createBlockData(data)); }
            catch (IllegalArgumentException unknown) { /* a block this server does not know */ }
        }
        if (desired.isEmpty()) return false;
        BlockView view;
        try {
            view = core.api().particle().visuals().open(plugin, player);
        } catch (IllegalStateException taken) {
            // another plugin holds the player's block view: a faint particle where the ghost block would be
            for (BlockPosition p : desired.keySet())
                core.particle(player, Particle.SMOKE, new Location(world, p.x() + 0.5, p.y() + 0.4, p.z() + 0.5), 4, null);
            return true;
        }
        view.replace(desired, 16);
        active.put(player.getUniqueId(), new Active(view, world.getUID(), List.copyOf(desired.keySet()), now + LIFETIME_MILLIS));
        return true;
    }

    private static boolean lineOfSight(Player player, Block cell) {
        Location eye = player.getEyeLocation();
        Vector to = new Vector(cell.getX() + 0.5, cell.getY() + 0.5, cell.getZ() + 0.5).subtract(eye.toVector());
        double distance = to.length();
        if (distance < 1e-6) return false;
        var hit = eye.getWorld().rayTraceBlocks(eye, to.normalize(), distance - 0.6, org.bukkit.FluidCollisionMode.NEVER, true);
        return hit == null || hit.getHitBlock() == null;
    }

    /** After a look or move: gone when looked at or approached. Cheap when nothing is showing. */
    public void check(Player player) {
        if (active.isEmpty()) return;
        Active shown = active.get(player.getUniqueId());
        if (shown == null) return;
        Location eye = player.getEyeLocation();
        if (eye.getWorld() == null || !eye.getWorld().getUID().equals(shown.world())) { end(player.getUniqueId()); return; }
        Vector look = eye.getDirection();
        for (BlockPosition p : shown.cells()) {
            double dx = p.x() + 0.5 - eye.getX(), dy = p.y() + 0.5 - eye.getY(), dz = p.z() + 0.5 - eye.getZ();
            double angle = AfterimageSpots.angle3d(look.getX(), look.getY(), look.getZ(), dx, dy, dz);
            if (AfterimageSpots.vanishes(angle, Math.hypot(dx, dz))) {
                if (!config.denied(Key.HALLUCINATIONS, player)) SoundCues.play(config.volumeFor(player), player, new Location(eye.getWorld(), p.x() + 0.5, p.y() + 0.5, p.z() + 0.5), cues.apply("afterimage_vanish"),
                        org.bukkit.SoundCategory.AMBIENT, null);
                end(player.getUniqueId());
                return;
            }
        }
    }

    public void tick(long now) {
        if (active.isEmpty()) return;
        for (UUID id : active.keySet().toArray(UUID[]::new)) {
            Active shown = active.get(id);
            Player player = Bukkit.getPlayer(id);
            if (player == null || !player.isOnline() || now >= shown.until() || shown.view().isClosed()
                    || config.denied(Key.HALLUCINATIONS, player)) end(id);
            else check(player);
        }
    }

    /** Restores the real blocks (Core sends the current block state of each cell). */
    public void end(UUID player) {
        Active shown = active.remove(player);
        if (shown == null) return;
        try { shown.view().close(); }
        catch (RuntimeException failure) { core.high("Afterimage cleanup failed: " + failure.getMessage()); }
    }

    public void shutdown() {
        for (UUID id : active.keySet().toArray(UUID[]::new)) end(id);
        active.clear();
    }
}
