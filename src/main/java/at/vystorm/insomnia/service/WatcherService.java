package at.vystorm.insomnia.service;

import at.vystorm.insomnia.InsomniaFlags.Key;
import at.vystorm.insomnia.config.InsomniaConfig;

import Vystorm.vystorm_core.schedule.TaskGroup;
import at.vystorm.insomnia.core.CoreBridge;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Vector;

import java.util.EnumMap;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * The Watcher (0.33.0): a dark figure 24 to 40 blocks away, in the dark and in plain sight, that only its owner sees.
 * It is an invisible marker armor stand (no hitbox, no collision, no AI, invulnerable, never saved with the chunk)
 * hidden from everyone by default and shown to the owner alone; its dark clothes are client-side equipment packets
 * for the owner, so the server entity holds no items and can drop nothing. It vanishes when looked at for two
 * seconds, when approached, after 45 s, and when the owner leaves, dies, sleeps or changes world. Tagged so that a
 * leftover after a crash is removed at start and when its chunk loads. Server thread; costs one map check per second
 * while nobody sees one.
 */
public final class WatcherService {
    public static final String TAG = "insomnia_watcher";
    public static final String SCOREBOARD_TAG = "vystorm_insomnia_watcher";
    private static final int ATTEMPTS = 16;
    private static final int VERTICAL = 8;

    private final Plugin plugin;
    private final CoreBridge core;
    private final TaskGroup tasks;
    private final Random random = new Random();
    private final WatcherBook book = new WatcherBook();
    private long lastTick;

    private final InsomniaConfig config;

    public WatcherService(Plugin plugin, CoreBridge core, InsomniaConfig config) {
        this.config = config;
        this.plugin = plugin;
        this.core = core;
        this.tasks = core.api().tasks().of(plugin, "watcher");
    }

    public boolean active(UUID owner) { return book.of(owner) != null; }

    /** Sound cues by id (config {@code sounds.*}); silent until set. */
    private java.util.function.Function<String, SoundCues.Cue> cues = id -> null;

    public void cues(java.util.function.Function<String, SoundCues.Cue> cues) { this.cues = cues; }

    /** True for a tagged Watcher that no running sighting owns (left behind by a crash or an older run). */
    public boolean isOrphan(Entity entity) {
        if (!(entity instanceof ArmorStand) || book.tracks(entity.getUniqueId())) return false;
        return entity.getScoreboardTags().contains(SCOREBOARD_TAG) || core.getNbt(entity, TAG) != null;
    }

    /** Removes every tagged Watcher in loaded chunks (start). */
    public void cleanupOrphans() {
        if (at.vystorm.insomnia.Threads.folia()) return; // no world scans on Folia; orphans are removed when their chunk loads
        for (World world : Bukkit.getWorlds())
            for (ArmorStand stand : world.getEntitiesByClass(ArmorStand.class))
                if (isOrphan(stand)) stand.remove();
    }

    /**
     * Places a Watcher for {@code owner}; {@code preview} (admin) also accepts a lit spot. False when there is no
     * spot or the owner already has one.
     */
    public boolean show(Player owner, long now, boolean preview) {
        if (active(owner.getUniqueId())) return false;
        Location spot = spot(owner, preview);
        if (spot == null || config.deniedAt(Key.INSOMNIA_MOBS, spot)) return false;
        ArmorStand stand = owner.getWorld().spawn(spot, ArmorStand.class, s -> {
            // hidden before the first spawn packet can leave, like the nightmare mobs
            s.setVisibleByDefault(false);
            s.setPersistent(false);
            s.setMarker(true);
            s.setVisible(false);
            s.setGravity(false);
            s.setInvulnerable(true);
            s.setSilent(true);
            s.setBasePlate(false);
            s.setArms(true);
            s.setCollidable(false);
            s.setCanPickupItems(false);
            s.addScoreboardTag(SCOREBOARD_TAG);
            for (EquipmentSlot slot : new EquipmentSlot[] {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
                s.addEquipmentLock(slot, ArmorStand.LockType.ADDING_OR_CHANGING);
                s.addEquipmentLock(slot, ArmorStand.LockType.REMOVING_OR_CHANGING);
            }
        });
        if (!stand.isValid()) return false; // a protection plugin cancelled the spawn
        try {
            core.setNbt(stand, TAG, owner.getUniqueId().toString());
            owner.showEntity(plugin, stand);
        } catch (RuntimeException failure) {
            stand.remove();
            core.high("Watcher not shown: " + failure.getMessage());
            return false;
        }
        SoundCues.play(config.volumeFor(owner), owner, towards(owner, spot), cues.apply("watcher_appear"), org.bukkit.SoundCategory.AMBIENT, null);
        book.add(new WatcherBook.Sighting(owner.getUniqueId(), stand.getUniqueId(), spot.getWorld().getUID(),
                spot.getX(), spot.getY(), spot.getZ(), now, 0L));
        UUID ownerId = owner.getUniqueId();
        tasks.later(2L, () -> dress(ownerId));
        return true;
    }

    /** The dark clothes, sent only to the owner (the entity itself stays empty). */
    private void dress(UUID ownerId) {
        WatcherBook.Sighting s = book.of(ownerId);
        Player owner = Bukkit.getPlayer(ownerId);
        if (s == null || owner == null) return;
        Entity entity = Bukkit.getEntity(s.entity());
        if (!(entity instanceof ArmorStand stand) || !stand.isValid()) return;
        Map<EquipmentSlot, ItemStack> clothes = new EnumMap<>(EquipmentSlot.class);
        clothes.put(EquipmentSlot.HEAD, dark(Material.LEATHER_HELMET));
        clothes.put(EquipmentSlot.CHEST, dark(Material.LEATHER_CHESTPLATE));
        clothes.put(EquipmentSlot.LEGS, dark(Material.LEATHER_LEGGINGS));
        clothes.put(EquipmentSlot.FEET, dark(Material.LEATHER_BOOTS));
        owner.sendEquipmentChange(stand, clothes);
    }

    private static ItemStack dark(Material material) {
        ItemStack item = new ItemStack(material);
        if (item.getItemMeta() instanceof LeatherArmorMeta meta) {
            meta.setColor(Color.fromRGB(0x15, 0x14, 0x1A));
            item.setItemMeta(meta);
        }
        return item;
    }

    /** A dark, standable spot in front of the player with a clear line of sight. */
    private Location spot(Player owner, boolean preview) {
        Location eye = owner.getEyeLocation();
        World world = eye.getWorld();
        if (world == null) return null;
        for (int attempt = 0; attempt < ATTEMPTS; attempt++) {
            double yaw = Math.toRadians(eye.getYaw() + (random.nextDouble() * 120.0 - 60.0));
            double distance = WatcherBook.MIN_DISTANCE + random.nextDouble() * (WatcherBook.MAX_DISTANCE - WatcherBook.MIN_DISTANCE);
            int x = (int) Math.floor(eye.getX() - Math.sin(yaw) * distance);
            int z = (int) Math.floor(eye.getZ() + Math.cos(yaw) * distance);
            if (!world.isChunkLoaded(x >> 4, z >> 4) || !at.vystorm.insomnia.Threads.owns(new Location(world, x, 0, z))) continue;
            Block feet = standable(world, x, owner.getLocation().getBlockY(), z);
            if (feet == null) continue;
            if (!WatcherBook.distanceOk(Math.hypot(x + 0.5 - eye.getX(), z + 0.5 - eye.getZ()))) continue;
            if (!preview && !WatcherBook.darkEnough(feet.getLightLevel())) continue;
            Location head = new Location(world, x + 0.5, feet.getY() + 1.6, z + 0.5);
            if (!clearSight(eye, head)) continue;
            Location at = new Location(world, x + 0.5, feet.getY(), z + 0.5);
            Vector back = eye.toVector().subtract(at.toVector());
            at.setYaw((float) Math.toDegrees(Math.atan2(-back.getX(), back.getZ())));
            return at;
        }
        return null;
    }

    private Block standable(World world, int x, int baseY, int z) {
        int low = Math.max(world.getMinHeight() + 1, baseY - VERTICAL), high = Math.min(world.getMaxHeight() - 3, baseY + VERTICAL);
        for (int offset = 0; offset <= VERTICAL; offset++) {
            for (int y : offset == 0 ? new int[] {baseY} : new int[] {baseY + offset, baseY - offset}) {
                if (y < low || y > high) continue;
                Block feet = world.getBlockAt(x, y, z);
                Block head = feet.getRelative(0, 1, 0);
                if (feet.isPassable() && !feet.isLiquid() && head.isPassable() && !head.isLiquid()
                        && core.api().compat().gameplay().isSolid(feet.getRelative(0, -1, 0))) return feet;
            }
        }
        return null;
    }

    private static boolean clearSight(Location eye, Location target) {
        Vector to = target.toVector().subtract(eye.toVector());
        double distance = to.length();
        if (distance < 1e-6) return false;
        var hit = eye.getWorld().rayTraceBlocks(eye, to.normalize(), distance, FluidCollisionMode.NEVER, true);
        return hit == null || hit.getHitBlock() == null;
    }

    public void tick(long now) {
        long elapsed = lastTick == 0 ? 1000L : Math.min(2000L, Math.max(0L, now - lastTick));
        lastTick = now;
        if (book.isEmpty()) return;
        for (WatcherBook.Sighting sighting : book.all()) {
            Player owner = Bukkit.getPlayer(sighting.owner());
            // each sighting on its owner's thread (Folia)
            if (owner == null) watch(sighting, null, now, elapsed);
            else at.vystorm.insomnia.Threads.on(owner, () -> watch(sighting, owner, now, elapsed));
        }
    }

    private void watch(WatcherBook.Sighting s, Player owner, long now, long elapsed) {
        {
            if (book.of(s.owner()) == null) return;
            Entity entity = Bukkit.getEntity(s.entity());
            boolean present = owner != null && owner.isOnline() && !owner.isDead() && !owner.isSleeping()
                    && entity != null && entity.isValid() && owner.getWorld().getUID().equals(s.world());
            if (present && config.denied(Key.HALLUCINATIONS, owner)) {
                end(s.owner(), false);
                return;
            }
            double distance = Double.MAX_VALUE;
            if (present) {
                Location eye = owner.getEyeLocation();
                double dx = s.x() - eye.getX(), dy = s.y() + 1.6 - eye.getY(), dz = s.z() - eye.getZ();
                distance = Math.hypot(dx, dz);
                Vector look = eye.getDirection();
                boolean looking = AfterimageSpots.angle3d(look.getX(), look.getY(), look.getZ(), dx, dy, dz) < WatcherBook.GAZE_ANGLE
                        && clearSight(eye, new Location(eye.getWorld(), s.x(), s.y() + 1.6, s.z()));
                s = book.gaze(s.owner(), looking, elapsed);
                if (looking) dress(s.owner()); // keeps the clothes after the client re-tracked the entity
            }
            WatcherBook.End end = WatcherBook.decide(s, now, present, distance);
            if (end != WatcherBook.End.NONE) end(s.owner(), end == WatcherBook.End.LOOKED_AT || end == WatcherBook.End.APPROACHED);
        }
    }

    /** Removes the owner's Watcher; {@code puff}: a little smoke where it stood, for the owner only. */
    public void end(UUID owner, boolean puff) {
        WatcherBook.Sighting s = book.remove(owner);
        if (s == null) return;
        Entity entity = Bukkit.getEntity(s.entity());
        if (entity != null) at.vystorm.insomnia.Threads.on(entity, entity::remove); // on its own thread (Folia)
        Player player = Bukkit.getPlayer(owner);
        if (puff && player != null && player.getWorld().getUID().equals(s.world())) {
            Location where = new Location(player.getWorld(), s.x(), s.y() + 1.0, s.z());
            core.particle(player, Particle.SMOKE, where, 8, null);
            SoundCues.play(config.volumeFor(player), player, towards(player, where), cues.apply("watcher_vanish"), org.bukkit.SoundCategory.AMBIENT, null);
        }
    }

    /**
     * A quiet sound 24-40 blocks away would not be heard: it plays 6 blocks from the player in the Watcher's direction,
     * so it still comes from where the figure stood.
     */
    private static Location towards(Player player, Location target) {
        Location eye = player.getEyeLocation();
        Vector to = target.toVector().subtract(eye.toVector());
        double length = to.length();
        if (length < 1e-6) return eye;
        return eye.clone().add(to.multiply(Math.min(6.0, length) / length));
    }

    /** A Watcher never drops anything, whatever ends it. */
    public boolean handleDeath(EntityDeathEvent event) {
        if (!book.tracks(event.getEntity().getUniqueId()) && !isOrphan(event.getEntity())) return false;
        event.getDrops().clear();
        event.setDroppedExp(0);
        return true;
    }

    public void shutdown() {
        for (WatcherBook.Sighting s : book.all()) end(s.owner(), false);
        book.clear();
        tasks.close();
    }
}
