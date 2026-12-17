package at.vystorm.insomnia.dream;


import Vystorm.vystorm_core.worlds.*;
import at.vystorm.insomnia.dream.world.DreamLayout;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.util.*;

/** The nightmare dungeon of a dream visit: its waves, their spawning and retries, and the finished dungeon. Server thread only. */
final class DreamNightmares {
    private final DreamService s;

    DreamNightmares(DreamService s) { this.s = s; }

    void startNightmareIfNear(DreamService.DreamVisit visit, Player player, Location location) {
        DreamLayout.Dungeon keep = s.dungeon(DreamLayout.DungeonType.NIGHTMARE_KEEP, visit.tower.side());
        if (s.companions.hostOf(player.getUniqueId()).isPresent() || keep == null || visit.nightmareStarted || !DreamService.near(location, keep.encounterSpawn(), 4.5)) return;
        visit.nightmareStarted = true; visit.nightmareWave = 0;
        visit.nightmareStartedAt = System.currentTimeMillis();
        visit.modifiers = s.weeklies().weeklyModifiers();
        if (!visit.modifiers.isEmpty()) s.tell(player, "weekly.started", "modifiers", s.weeklies().modifierNames(player, visit.modifiers));
        beginWave(visit, player);
    }

    void advanceNightmare(DreamService.DreamVisit visit, Player player, long now) {
        if (visit.stalledAt != 0) return;
        if (visit.waveKills < visit.waveExpected) {
            if (visit.waveSpawned < visit.waveExpected && now >= visit.nextSpawnRetry) {
                visit.nextSpawnRetry = now + 5_000L;
                int before = visit.waveSpawned;
                spawnWave(visit, player);
                if (visit.mobs.isEmpty() && before == visit.waveSpawned && ++visit.spawnAttempts >= 3) {
                    visit.stalledAt = now;
                    s.tell(player, "wave_stalled");
                }
            }
            return;
        }
        List<Integer> waves = s.config.dreamNightmareWaves();
        if (visit.nightmareWave < waves.size()) { beginWave(visit, player); return; }
        visit.nightmareDone = true;
        DreamLayout.Dungeon keep = s.dungeon(DreamLayout.DungeonType.NIGHTMARE_KEEP, visit.tower.side());
        if (keep != null) completeDungeon(visit, player, keep);
        if (!visit.modifiers.isEmpty()) s.weeklies().finishWeekly(player, now - visit.nightmareStartedAt);
    }

    void reportWave(UUID owner, DreamService.DreamVisit visit) {
        Player host = Bukkit.getPlayer(owner);
        if (host == null) return;
        var viewers = new ArrayList<>(s.companions.companionsOf(owner));
        viewers.add(owner);
        for (UUID id : viewers) {
            Player viewer = Bukkit.getPlayer(id);
            if (viewer != null) s.tell(viewer, "wave_progress", "player", host.getName(), "wave", visit.nightmareWave,
                    "kills", visit.waveKills, "total", visit.waveExpected);
        }
    }

    public void retryWave(Player player) {
        DreamService.DreamVisit visit = s.active.get(player.getUniqueId());
        if (visit == null || visit.stalledAt == 0) return;
        long now = System.currentTimeMillis();
        visit.deadline += now - visit.stalledAt;
        visit.stalledAt = 0;
        visit.spawnAttempts = 0;
        visit.nextSpawnRetry = now;
    }

    private void beginWave(DreamService.DreamVisit visit, Player owner) {
        List<Integer> waves = s.config.dreamNightmareWaves();
        if (visit.nightmareWave >= waves.size()) return;
        visit.waveExpected = Math.clamp(waves.get(visit.nightmareWave++) + (visit.modifiers.contains(WeeklyNightmare.Modifier.HORDE) ? 2 : 0), 1, 32);
        visit.spawnAttempts = 0; visit.waveSpawned = 0; visit.waveKills = 0; visit.mobs.clear();
        spawnWave(visit, owner);
        reportWave(owner.getUniqueId(), visit);
        s.tell(owner, "dream.nightmare_wave", "wave", visit.nightmareWave, "total", waves.size());
        if (visit.modifiers.contains(WeeklyNightmare.Modifier.DARKNESS)) {
            List<UUID> dreamers = new ArrayList<>(s.companions.companionsOf(owner.getUniqueId()));
            dreamers.add(owner.getUniqueId());
            for (UUID id : dreamers) { Player p = Bukkit.getPlayer(id);
                if (p != null) p.addPotionEffect(new org.bukkit.potion.PotionEffect(org.bukkit.potion.PotionEffectType.DARKNESS, 20 * 12, 0, false, false)); }
        }
    }

    private void spawnWave(DreamService.DreamVisit visit, Player owner) {
        DreamLayout.Dungeon keep = s.dungeon(DreamLayout.DungeonType.NIGHTMARE_KEEP, visit.tower.side());
        if (keep == null || s.world == null || s.world.world() == null) return;
        List<DreamLayout.BlockPos> safeAnchors = keep.puzzleAnchors();
        // The dream world is locked to daylight; these wardens do not burn in open arenas.
        EntityType[] types = {EntityType.HUSK, EntityType.VINDICATOR, EntityType.WITHER_SKELETON};
        for (int i = visit.waveSpawned; i < visit.waveExpected; i++) {
            Location spawn = null;
            for (int offset = 0; offset < safeAnchors.size(); offset++) {
                var anchor = safeAnchors.get((i + offset + visit.spawnAttempts) % safeAnchors.size());
                Location candidate = DreamService.blockLocation(s.world.world(), anchor).add(i % 2 == 0 ? -0.65 : 0.65, 0, (i % 3 - 1) * 0.4);
                Block feet = candidate.getBlock();
                if (feet.isPassable() && feet.getRelative(0, 1, 0).isPassable() && feet.getRelative(0, -1, 0).getType().isSolid()) {
                    spawn = candidate;
                    break;
                }
            }
            if (spawn == null) continue;
            Entity entity;
            try {
                s.spawningWave = true;
                Class<? extends Entity> entityClass = types[(visit.nightmareWave + i) % types.length].getEntityClass();
                if (entityClass == null || !Mob.class.isAssignableFrom(entityClass)) continue;
                entity = s.world.world().spawn(spawn, entityClass.asSubclass(Mob.class),
                        spawned -> spawned.setVisibleByDefault(false));
            }
            catch (RuntimeException spawnFailure) { continue; }
            finally { s.spawningWave = false; }
            if (!(entity instanceof Mob mob) || !entity.isValid()) { if (entity != null) entity.remove(); continue; }
            var pdc = entity.getPersistentDataContainer();
            pdc.set(s.mobKey, PersistentDataType.BYTE, (byte) 1);
            pdc.set(s.ownerKey, PersistentDataType.STRING, owner.getUniqueId().toString());
            pdc.set(s.visitKey, PersistentDataType.STRING, visit.sessionId);
            mob.setRemoveWhenFarAway(false); mob.setPersistent(true); mob.setCanPickupItems(false); mob.setTarget(owner);
            for (WeeklyNightmare.Modifier modifier : visit.modifiers) {
                org.bukkit.potion.PotionEffectType effect = switch (modifier) {
                    case SWIFT -> org.bukkit.potion.PotionEffectType.SPEED;
                    case ARMORED -> org.bukkit.potion.PotionEffectType.RESISTANCE;
                    case FEROCIOUS -> org.bukkit.potion.PotionEffectType.STRENGTH;
                    default -> null;
                };
                if (effect != null) mob.addPotionEffect(new org.bukkit.potion.PotionEffect(effect, org.bukkit.potion.PotionEffect.INFINITE_DURATION, 0, false, false));
            }
            s.api.compat().platform().customName(mob, net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer.legacySection()
                    .deserialize(s.config.messages().text(owner, "dream.mob_name")));
            mob.setCustomNameVisible(false);
            for (Player online : Bukkit.getOnlinePlayers()) if (!s.sharing().shares(owner.getUniqueId(), online.getUniqueId())) online.hideEntity(s.plugin, entity);
            for (Player online : Bukkit.getOnlinePlayers()) if (s.sharing().shares(owner.getUniqueId(), online.getUniqueId())) online.showEntity(s.plugin, entity);
            visit.mobs.add(entity.getUniqueId());
            visit.waveSpawned++;
            visit.spawnAttempts = 0;
        }
    }

    void completeDungeon(DreamService.DreamVisit visit, Player player, DreamLayout.Dungeon dungeon) {
        if (visit.claimed.contains(dungeon.id())) return;
        ItemStack[] reward = s.rewards().parseRewards(dungeon.id());
        if (reward.length == 0) { s.tell(player, "dream.reward_unconfigured"); return; }
        String claimId = DreamService.stableClaimId(visit.sessionId, dungeon.id());
        int chapter = -1;
        if (s.rewards().questAvailable(player)) {
            var progress = s.quests.progress(player.getUniqueId());
            if (progress.active() && progress.required() == dungeon.type()) chapter = progress.stage();
        }
        s.rewards().queueReward(player, claimId, dungeon.id(), dungeon.type(), chapter, reward);
    }
}
