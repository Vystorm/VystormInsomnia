package at.vystorm.insomnia.service;

import at.vystorm.insomnia.InsomniaFlags.Key;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;

import Vystorm.vystorm_core.mob.MobRefs;

import java.util.Optional;
import java.util.Set;

/** Spawns an Insomnia mob near a tired player: a standable place, the tier's scale and attributes. Server thread (Folia: the player's region thread). */
final class MobSpawning {
    private final InsomniaMobService ms;

    MobSpawning(InsomniaMobService ms) { this.ms = ms; }

    public boolean spawn(Player owner, int tierId, long now) {
        InsomniaMobService.Tier tier = ms.tiers.stream().filter(candidate -> candidate.id() == tierId).findFirst().orElse(null);
        if (tier == null || ms.mobs.size() >= ms.config.maxMobsGlobal()) return false;
        if (ms.byOwner.getOrDefault(owner.getUniqueId(), Set.of()).size() >= ms.config.maxMobsPerPlayer()) return false;
        Location location = ms.spawnLocation(owner);
        if (location == null || ms.config.deniedAt(Key.INSOMNIA_MOBS, location)) return false;
        int vanilla = tier.types().size();
        int pick = ms.random.nextInt(vanilla + tier.customMobs().size());
        LivingEntity living = null;
        if (pick >= vanilla) {
            Custom result = spawnCustom(tier.customMobs().get(pick - vanilla), location, tier.mobLevel());
            if (result.unknown()) return false; // a spawn may have happened: neither retry nor replace it
            living = result.entity();
            if (living == null && vanilla == 0) return false;
            if (living == null) pick = ms.random.nextInt(vanilla);
        }
        if (living == null) {
            living = spawnVanilla(owner, location, tier.types().get(pick));
            if (living == null) return false;
            scale(living, tier);
        }
        if (living instanceof Mob mob) {
            mob.setTarget(owner);
            mob.setPersistent(false);
            mob.setRemoveWhenFarAway(true);
            mob.setCanPickupItems(false);
        }
        ms.track(living, owner, tier.id(), now);
        return true;
    }

    private static LivingEntity spawnVanilla(Player owner, Location location, EntityType type) {
        Class<? extends Entity> entityClass = type.getEntityClass();
        if (entityClass == null || !LivingEntity.class.isAssignableFrom(entityClass)) return null;
        // Apply default visibility before the world tracker can send any spawn packet.
        // Hiding an already spawned entity briefly exposes it to other clients.
        return owner.getWorld().spawn(location, entityClass.asSubclass(LivingEntity.class),
                spawned -> spawned.setVisibleByDefault(false));
    }

    /** A plugin mob spawn: the mob, nothing (a vanilla type may stand in) or an unknown outcome (do nothing more). */
    record Custom(LivingEntity entity, boolean unknown) {
        static final Custom NONE = new Custom(null, false);
        static final Custom UNKNOWN = new Custom(null, true);
    }

    /**
     * Spawns a MythicMobs or Vystorm Mobs mob through Core ({@code api.mobs().refs()}). Those plugins spawn the entity
     * themselves, so default visibility is switched off right after, in the same tick, before the tracker sends it to
     * other players. Health and damage multipliers are not applied: the mob keeps the stats its plugin gives it.
     */
    Custom spawnCustom(String ref, Location location, int level) {
        Optional<Entity> spawned;
        try {
            spawned = ms.core.api().mobs().refs().spawn(ref, location, level, ms.plugin == null ? "VystormInsomnia" : ms.plugin.getName());
        } catch (MobRefs.UnknownOutcomeException unknown) {
            return Custom.UNKNOWN;
        } catch (RuntimeException | LinkageError failure) {
            spawned = Optional.empty();
        }
        if (spawned == null || spawned.isEmpty()) {
            ms.customMobFailed(ref);
            return Custom.NONE;
        }
        if (!(spawned.get() instanceof LivingEntity living)) {
            spawned.get().remove();
            ms.customMobFailed(ref);
            return Custom.NONE;
        }
        living.setVisibleByDefault(false);
        return new Custom(living, false);
    }

    /**
     * Searches around the player's own height instead of the surface, so players in caves or the Nether are
     * reached. Unloaded chunks are skipped (no sync loads), and nothing spawns in or next to protected areas
     * (Core regions with market priority or higher: spawn, safe, arena, market).
     */
    Location spawnLocation(Player player) {
        int min = Math.max(2, ms.config.mobMinDistance());
        int max = Math.max(min, ms.config.mobMaxDistance());
        World world = player.getWorld();
        Location origin = player.getLocation();
        if (ms.regions != null && ms.regions.protectedArea(origin)) return null;
        for (int attempt = 0; attempt < InsomniaMobService.SPAWN_ATTEMPTS; attempt++) {
            double angle = ms.random.nextDouble() * Math.PI * 2.0;
            double distance = min + ms.random.nextDouble() * (max - min);
            int x = (int) Math.floor(origin.getX() + Math.cos(angle) * distance);
            int z = (int) Math.floor(origin.getZ() + Math.sin(angle) * distance);
            if (!world.isChunkLoaded(x >> 4, z >> 4)) continue;
            Location candidate = standableNear(world, x, origin.getBlockY(), z);
            if (candidate == null || (ms.regions != null && ms.regions.protectedArea(candidate))) continue;
            return candidate;
        }
        return null;
    }

    private Location standableNear(World world, int x, int baseY, int z) {
        int low = Math.max(world.getMinHeight() + 1, baseY - InsomniaMobService.VERTICAL_SEARCH);
        int high = Math.min(world.getMaxHeight() - 2, baseY + InsomniaMobService.VERTICAL_SEARCH);
        for (int offset = 0; offset <= InsomniaMobService.VERTICAL_SEARCH; offset++) {
            for (int y : offset == 0 ? new int[] {baseY} : new int[] {baseY + offset, baseY - offset}) {
                if (y < low || y > high) continue;
                Block feet = world.getBlockAt(x, y, z);
                Block head = feet.getRelative(BlockFace.UP);
                Block floor = feet.getRelative(BlockFace.DOWN);
                if (feet.isPassable() && !feet.isLiquid() && head.isPassable() && !head.isLiquid() && ms.core.api().compat().gameplay().isSolid(floor)) {
                    return new Location(world, x + 0.5, y, z + 0.5);
                }
            }
        }
        return null;
    }

    private void scale(LivingEntity entity, InsomniaMobService.Tier tier) {
        scaleAttribute(entity, ms.core.api().compat().server().attribute("MAX_HEALTH", "GENERIC_MAX_HEALTH"), tier.healthMultiplier(), true);
        scaleAttribute(entity, ms.core.api().compat().server().attribute("ATTACK_DAMAGE", "GENERIC_ATTACK_DAMAGE"), tier.damageMultiplier(), false);
    }

    private static void scaleAttribute(LivingEntity entity, Attribute attribute, double multiplier, boolean heal) {
        AttributeInstance instance = entity.getAttribute(attribute);
        if (instance == null) return;
        instance.setBaseValue(Math.max(0.0001, instance.getBaseValue() * multiplier));
        if (heal) entity.setHealth(Math.min(instance.getValue(), entity.getMaxHealth()));
    }
}
