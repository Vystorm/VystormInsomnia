package at.vystorm.insomnia.service;


import at.vystorm.insomnia.config.InsomniaConfig;
import at.vystorm.insomnia.core.CoreBridge;
import at.vystorm.insomnia.integration.BloodMoonIntegration;
import at.vystorm.insomnia.integration.CityClaimIntegration;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.EntityTargetLivingEntityEvent;
import org.bukkit.event.inventory.InventoryPickupItemEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

public final class InsomniaMobService {
    /** Internal part of this class, see {@link MobSpawning}; made on first use (stateless, so a second copy from a race does no harm; a Mockito spy gets its own). */
    private MobSpawning spawningPart;
    MobSpawning spawning() {
        MobSpawning h = spawningPart;
        if (h == null) spawningPart = h = new MobSpawning(this);
        return h;
    }
    /** Internal part of this class, see {@link MobLoot}; made on first use (stateless, so a second copy from a race does no harm; a Mockito spy gets its own). */
    private MobLoot lootPart;
    MobLoot loot() {
        MobLoot h = lootPart;
        if (h == null) lootPart = h = new MobLoot(this);
        return h;
    }
    public record DropDefinition(Material material, double chance, int min, int max) {}
    /**
     * One mob tier. {@code customMobs} (0.40.0) are MythicMobs or Vystorm Mobs references from {@code entities}
     * ({@code mythic:ID}, {@code vystorm:ID}), spawned through Core with level {@code mobLevel} and their own stats.
     */
    public record Tier(int id, double minFatigue, List<EntityType> types, double healthMultiplier,
                       double damageMultiplier, List<DropDefinition> drops, List<String> customMobs, int mobLevel) {
        public Tier(int id, double minFatigue, List<EntityType> types, double healthMultiplier,
                    double damageMultiplier, List<DropDefinition> drops) {
            this(id, minFatigue, types, healthMultiplier, damageMultiplier, drops, List.of(), Math.max(1, id));
        }
    }

    /** Whether an {@code entities} entry names a mob of another plugin ({@code mythic:}, {@code mythicmobs:}, {@code vystorm:}). */
    static boolean customMobRef(String raw) {
        if (raw == null) return false;
        int colon = raw.indexOf(':');
        if (colon <= 0 || colon == raw.trim().length() - 1) return false;
        String prefix = raw.substring(0, colon).trim().toLowerCase(java.util.Locale.ROOT);
        return prefix.equals("mythic") || prefix.equals("mythicmobs") || prefix.equals("vystorm");
    }

    /** References that failed to spawn since the last reload; each is reported once. */
    private final Set<String> reportedCustomMobs = java.util.concurrent.ConcurrentHashMap.newKeySet();

    void customMobFailed(String ref) {
        if (!reportedCustomMobs.add(ref.toLowerCase(java.util.Locale.ROOT))) return;
        String text = "mobs.yml: '" + ref + "' could not be spawned (is MythicMobs or Vystorm Mobs installed, and does it know"
                + " this mob?); the tier uses its other entities instead";
        try { core.high(text); } catch (RuntimeException ignored) { if (plugin != null) plugin.getLogger().warning(text); }
    }
    record MobMeta(UUID owner, int tier, long expiresAt) {}

    private static final String TAG_MOB = "insomnia_mob";
    private static final String TAG_OWNER = "insomnia_owner";
    private static final String TAG_TIER = "insomnia_tier";
    static final String TAG_DROP_OWNER = "insomnia_drop_owner";
    static final int SPAWN_ATTEMPTS = 8;
    static final int VERTICAL_SEARCH = 6;

    final JavaPlugin plugin;
    final InsomniaConfig config;
    final CoreBridge core;
    private final FatigueService fatigue;
    private final BloodMoonIntegration bloodMoon;
    final CityClaimIntegration regions;
    final Random random = new Random();
    final Map<UUID, MobMeta> mobs = new java.util.concurrent.ConcurrentHashMap<>();
    final Map<UUID, Set<UUID>> byOwner = java.util.Collections.synchronizedMap(new HashMap<>());
    private final Map<UUID, Long> nextCheck = java.util.Collections.synchronizedMap(new HashMap<>());
    final ShardRewardLimiter shardRewards = new ShardRewardLimiter();
    List<Tier> tiers = List.of();
    private List<String> warnings = List.of();
    /** Per-tier Core loot override ({@code tiers.<id>.loot_table}); blank = {@link InsomniaMobLoot#CATEGORY}. */
    Map<Integer, String> lootOverrides = Map.of();
    /** Mob level per tier for its loot ({@code tiers.<id>.loot_level}, default 15 x tier id). */
    Map<Integer, Integer> lootLevels = Map.of();
    long nextLootWarningAt;

    public InsomniaMobService(JavaPlugin plugin, InsomniaConfig config, CoreBridge core,
                              FatigueService fatigue, BloodMoonIntegration bloodMoon, CityClaimIntegration regions) {
        this.regions = regions;
        this.plugin = plugin;
        this.config = config;
        this.core = core;
        this.fatigue = fatigue;
        this.bloodMoon = bloodMoon;
        reload();
    }

    public void reload() {
        ConfigurationSection root = config.mobTiers();
        List<Tier> loaded = new ArrayList<>();
        List<String> problems = new ArrayList<>();
        Map<Integer, String> overrides = new HashMap<>();
        Map<Integer, Integer> levels = new HashMap<>();
        if (root != null) {
            for (String key : root.getKeys(false)) {
                ConfigurationSection section = root.getConfigurationSection(key);
                if (section == null) {
                    problems.add("mobs.yml: tier '" + key + "' is not a section and was skipped");
                    continue;
                }
                if (!section.getBoolean("enabled", true)) continue;
                int id;
                try { id = Integer.parseInt(key); }
                catch (NumberFormatException ignored) {
                    problems.add("mobs.yml: tier key '" + key + "' is not a number and was skipped");
                    continue;
                }

                List<EntityType> types = new ArrayList<>();
                List<String> custom = new ArrayList<>();
                for (String raw : section.getStringList("entities")) {
                    if (customMobRef(raw)) {
                        custom.add(raw.trim());
                        continue;
                    }
                    try {
                        EntityType type = EntityType.valueOf(raw.toUpperCase());
                        if (type.isAlive()) types.add(type);
                        else problems.add("mobs.yml: tier " + key + " entity '" + raw + "' is not a living entity");
                    } catch (IllegalArgumentException ignored) {
                        problems.add("mobs.yml: tier " + key + " has unknown entity '" + raw + "'");
                    }
                }
                List<DropDefinition> drops = new ArrayList<>();
                ConfigurationSection dropRoot = section.getConfigurationSection("drops");
                if (dropRoot != null) {
                    for (String dropKey : dropRoot.getKeys(false)) {
                        ConfigurationSection drop = dropRoot.getConfigurationSection(dropKey);
                        if (drop == null) {
                            problems.add("mobs.yml: tier " + key + " drop '" + dropKey + "' is not a section and was skipped");
                            continue;
                        }
                        Material material = Material.matchMaterial(drop.getString("material", ""));
                        if (material == null) {
                            problems.add("mobs.yml: tier " + key + " drop '" + dropKey + "' has unknown material '" + drop.getString("material", "") + "'");
                            continue;
                        }
                        int min = Math.max(1, drop.getInt("min", 1));
                        int max = Math.max(min, drop.getInt("max", min));
                        drops.add(new DropDefinition(material, Math.max(0.0, Math.min(1.0, drop.getDouble("chance", 0.0))), min, max));
                    }
                }
                String override = section.getString("loot_table", "");
                if (override != null && !override.isBlank()) overrides.put(id, override.trim());
                levels.put(id, Math.max(0, Math.min(1000, section.getInt("loot_level", MobLoot.defaultLootLevel(id)))));
                if (types.isEmpty() && custom.isEmpty()) problems.add("mobs.yml: tier " + key + " has no valid entities and was skipped");
                else loaded.add(new Tier(id, section.getDouble("min_fatigue", 70.0), List.copyOf(types),
                        Math.max(0.1, section.getDouble("health_multiplier", 1.0)),
                        Math.max(0.1, section.getDouble("damage_multiplier", 1.0)), List.copyOf(drops),
                        List.copyOf(custom), Math.max(1, section.getInt("mob_level", id))));
            }
        }
        loaded.sort(Comparator.comparingDouble(Tier::minFatigue));
        tiers = List.copyOf(loaded);
        lootOverrides = Map.copyOf(overrides);
        lootLevels = Map.copyOf(levels);
        // Own drop tables for Core weighted loot; one replace per owner, so a reload swaps all of them.
        if (plugin != null && plugin.isEnabled()) {
            try {
                core.api().loot().replace(plugin, InsomniaMobLoot.tables(tiers));
            } catch (RuntimeException failure) {
                problems.add("Core loot tables not registered, mob drops use the built-in roll: " + failure.getMessage());
            }
        }
        warnings = List.copyOf(problems);
        reportedCustomMobs.clear();
    }

    /** Entries skipped by the last reload, for the log. */
    public List<String> warnings() { return warnings; }

    public void cleanupOrphans() {
        if (at.vystorm.insomnia.Threads.folia()) return; // no world scans on Folia; orphans are removed when their chunk loads
        for (World world : Bukkit.getWorlds()) {
            for (Entity entity : world.getEntities()) {
                if ("true".equalsIgnoreCase(core.getNbt(entity, TAG_MOB)) || core.getNbt(entity, MicrosleepService.TAG_PLACEHOLDER) != null
                        || core.getNbt(entity, MicrosleepService.TAG_CAMERA) != null) {
                    entity.remove();
                }
            }
        }
    }

    /** A tagged Insomnia mob that this runtime does not track (left behind by a crash). */
    public boolean isOrphan(Entity entity) {
        return !mobs.containsKey(entity.getUniqueId()) && "true".equalsIgnoreCase(core.getNbt(entity, TAG_MOB));
    }

    public void tick(long now) {
        shardRewards.prune(now, config.shardWindowMillis());
        for (Map.Entry<UUID, MobMeta> entry : mobs.entrySet().toArray(Map.Entry[]::new)) {
            UUID entityId = entry.getKey();
            MobMeta meta = entry.getValue();
            Entity entity = findEntity(entityId);
            if (entity == null) { unregister(entityId, meta.owner()); continue; }
            // on the mob's own thread (Folia)
            boolean ran = at.vystorm.insomnia.Threads.on(entity, () -> {
                Player owner = Bukkit.getPlayer(meta.owner());
                if (!entity.isValid() || owner == null || !owner.isOnline()
                        || now >= meta.expiresAt() || !entity.getWorld().equals(owner.getWorld()) || owner.isSleeping()) {
                    entity.remove();
                    unregister(entityId, meta.owner());
                    return;
                }
                if (entity instanceof Mob mob && !owner.equals(mob.getTarget())) mob.setTarget(owner);
            });
            if (!ran && !at.vystorm.insomnia.Threads.folia()) unregister(entityId, meta.owner());
        }

        if (!config.mobsEnabled() || tiers.isEmpty()) return;
        at.vystorm.insomnia.Threads.eachPlayer(player -> {
            UUID owner = player.getUniqueId();
            if (player.isDead() || player.isSleeping() || fatigue.fatigue(owner) < config.mobMinFatigue()) return;
            if (byOwner.getOrDefault(owner, Set.of()).size() >= config.maxMobsPerPlayer() || mobs.size() >= config.maxMobsGlobal()) return;
            long due = nextCheck.getOrDefault(owner, 0L);
            if (now < due) return;
            nextCheck.put(owner, now + config.mobCheckMillis());
            double chance = config.mobSpawnChance() * Math.max(0.0, bloodMoon.insomniaSpawnMultiplier(player));
            Tier tier = tierFor(fatigue.fatigue(owner));
            if (tier != null && random.nextDouble() <= Math.min(1.0, chance)) spawn(player, tier.id(), now);
        });
    }

    public boolean spawn(Player owner, int tierId, long now) { return spawning().spawn(owner, tierId, now); }

    /** Tags the entity, limits its visibility to the owner and registers it. */
    void track(Entity entity, Player owner, int tierId, long now) {
        core.setNbt(entity, TAG_MOB, "true");
        core.setNbt(entity, TAG_OWNER, owner.getUniqueId().toString());
        core.setNbt(entity, TAG_TIER, Integer.toString(tierId));
        InsomniaMobLoot.claim(core.api().loot().mobs(), plugin, entity);
        // every other player hides it on his own thread (Folia)
        at.vystorm.insomnia.Threads.eachPlayer(viewer -> {
            if (!viewer.getUniqueId().equals(owner.getUniqueId())) viewer.hideEntity(plugin, entity);
        });
        owner.showEntity(plugin, entity);
        MobMeta meta = new MobMeta(owner.getUniqueId(), tierId, now + config.mobLifetimeMillis());
        mobs.put(entity.getUniqueId(), meta);
        byOwner.computeIfAbsent(owner.getUniqueId(), ignored -> new HashSet<>()).add(entity.getUniqueId());
    }

    /** hideEntity only reaches players online at spawn time; a player joining later is hidden here. */
    public void hideFrom(Player viewer) {
        for (Map.Entry<UUID, MobMeta> entry : mobs.entrySet()) {
            if (entry.getValue().owner().equals(viewer.getUniqueId())) continue;
            Entity entity = findEntity(entry.getKey());
            if (entity != null) viewer.hideEntity(plugin, entity);
        }
    }

    /** Projectiles count for whoever shot them: the owner's arrows hit, a mob's arrows are the mob's. */
    private static Entity source(Entity damager) {
        if (damager instanceof Projectile projectile && projectile.getShooter() instanceof Entity shooter) return shooter;
        return damager;
    }

    public boolean handleDamage(EntityDamageByEntityEvent event) {
        Entity source = source(event.getDamager());
        MobMeta damagerMeta = mobs.get(source.getUniqueId());
        if (damagerMeta != null) {
            if (!(event.getEntity() instanceof Player player) || !player.getUniqueId().equals(damagerMeta.owner())) {
                event.setCancelled(true);
                return true;
            }
        }
        MobMeta victimMeta = mobs.get(event.getEntity().getUniqueId());
        if (victimMeta != null) {
            Player attacker = source instanceof Player p ? p : null;
            if (attacker == null || !attacker.getUniqueId().equals(victimMeta.owner())) {
                event.setCancelled(true);
                return true;
            }
        }
        return damagerMeta != null || victimMeta != null;
    }

    public boolean handleDeath(EntityDeathEvent event) { return loot().handleDeath(event); }


    public int lootLevel(int tier) { return loot().lootLevel(tier); }

    public String lootId(int tier) { return loot().lootId(tier); }


    public boolean handlePickup(EntityPickupItemEvent event) {
        String owner = core.getNbt(event.getItem(), TAG_DROP_OWNER);
        if (owner == null) return false;
        if (!(event.getEntity() instanceof Player player) || !player.getUniqueId().toString().equals(owner)) event.setCancelled(true);
        return true;
    }

    /** Hoppers and hopper minecarts must not collect drops meant for one player. */
    public boolean handleInventoryPickup(InventoryPickupItemEvent event) {
        if (core.getNbt(event.getItem(), TAG_DROP_OWNER) == null) return false;
        event.setCancelled(true);
        return true;
    }

    public boolean handleTarget(EntityTargetLivingEntityEvent event) {
        if (event.getTarget() == null) return false;
        MobMeta targetMeta = mobs.get(event.getTarget().getUniqueId());
        if (targetMeta != null) {
            event.setCancelled(true);
            return true;
        }
        MobMeta sourceMeta = mobs.get(event.getEntity().getUniqueId());
        if (sourceMeta != null && (!(event.getTarget() instanceof Player player) || !player.getUniqueId().equals(sourceMeta.owner()))) {
            event.setCancelled(true);
            return true;
        }
        return sourceMeta != null;
    }

    public boolean handleExplosion(EntityExplodeEvent event) {
        if (event.getEntity() == null || !mobs.containsKey(event.getEntity().getUniqueId())) return false;
        event.blockList().clear();
        return true;
    }

    public void clearOwner(UUID owner) {
        Set<UUID> ids = new HashSet<>(byOwner.getOrDefault(owner, Set.of()));
        for (UUID id : ids) {
            Entity entity = findEntity(id);
            if (entity != null) removeEntity(entity);
            mobs.remove(id);
        }
        byOwner.remove(owner);
    }

    public List<Integer> tierIds() { return tiers.stream().map(Tier::id).toList(); }

    /** Loaded tiers (sorted by min fatigue). */
    List<Tier> tiers() { return tiers; }

    public void shutdown() {
        for (UUID id : new HashSet<>(mobs.keySet())) {
            Entity entity = findEntity(id);
            if (entity != null) removeEntity(entity);
        }
        mobs.clear();
        byOwner.clear();
        nextCheck.clear();
    }

    private Tier tierFor(double value) {
        Tier selected = null;
        for (Tier tier : tiers) if (value >= tier.minFatigue()) selected = tier;
        return selected;
    }

    Location spawnLocation(Player player) { return spawning().spawnLocation(player); }




    void unregister(UUID entity, UUID owner) {
        mobs.remove(entity);
        Set<UUID> ids = byOwner.get(owner);
        if (ids != null) {
            ids.remove(entity);
            if (ids.isEmpty()) byOwner.remove(owner);
        }
    }

    /** Removed on the entity's own thread (Folia); while stopping one in another region stays until its chunk unloads. */
    private static void removeEntity(Entity entity) {
        at.vystorm.insomnia.Threads.on(entity, entity::remove);
    }

    private Entity findEntity(UUID uuid) {
        for (World world : Bukkit.getWorlds()) {
            Entity entity;
            try { entity=world.getEntity(uuid); }
            catch(NoSuchMethodError absent) { entity=Bukkit.getEntity(uuid);if(entity!=null && !entity.getWorld().equals(world)) entity=null; }
            if (entity != null) return entity;
        }
        return null;
    }
}
