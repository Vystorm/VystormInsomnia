package at.vystorm.insomnia.service;


import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;

/** What an Insomnia mob drops when it dies: Core loot tables by tier and the shard limit. Server thread (Folia: the mob's region thread). */
final class MobLoot {
    private final InsomniaMobService ms;

    MobLoot(InsomniaMobService ms) { this.ms = ms; }

    public boolean handleDeath(EntityDeathEvent event) {
        InsomniaMobService.MobMeta meta = ms.mobs.remove(event.getEntity().getUniqueId());
        if (meta == null) return false;
        ms.unregister(event.getEntity().getUniqueId(), meta.owner());
        event.getDrops().clear();
        event.setDroppedExp(0);
        InsomniaMobService.Tier tier = ms.tiers.stream().filter(value -> value.id() == meta.tier()).findFirst().orElse(null);
        if (tier == null) return true;
        long now = System.currentTimeMillis();
        // Core weighted loot when the own tier table is registered; otherwise the built-in roll below.
        if (ms.core.api().loot().exists(InsomniaMobLoot.tableId(tier.id()))) {
            dropCoreLoot(event, meta, tier, now);
            return true;
        }
        for (InsomniaMobService.DropDefinition drop : tier.drops()) {
            boolean shard = drop.material() == Material.ECHO_SHARD;
            double multiplier = shard ? ms.shardRewards.chance(meta.owner(), now, ms.config.shardWindowMillis(),
                    ms.config.shardCapPerWindow(), ms.config.shardDiminishingAfter()) : 1.0;
            if (multiplier <= 0 || ms.random.nextDouble() >= drop.chance() * multiplier) continue;
            int amount = drop.min() == drop.max() ? drop.min() : ms.random.nextInt(drop.min(), drop.max() + 1);
            if (shard) {
                amount = Math.min(amount, Math.max(0, ms.config.shardCapPerWindow() - ms.shardRewards.count(meta.owner(), now, ms.config.shardWindowMillis())));
                if (amount == 0) continue;
                for (int i = 0; i < amount; i++) ms.shardRewards.awarded(meta.owner(), now);
            }
            Item item = event.getEntity().getWorld().dropItemNaturally(event.getEntity().getLocation(), new ItemStack(drop.material(), amount));
            ms.core.setNbt(item, InsomniaMobService.TAG_DROP_OWNER, meta.owner().toString());
            item.setPickupDelay(10);
        }
        return true;
    }

    /** Default loot level of a tier: 15 per tier id (tier 1 = 15, tier 3 = 45). */
    static int defaultLootLevel(int tier) { return Math.max(0, tier) * 15; }

    /** Mob level of a tier for its loot (Core mob loot luck: the level, never the player's luck). */
    public int lootLevel(int tier) { return ms.lootLevels.getOrDefault(tier, defaultLootLevel(tier)); }

    /** Core table or category a tier rolls: the configured {@code loot_table} when Core knows it, else the category. */
    public String lootId(int tier) {
        return ms.core.api().loot().choose(ms.lootOverrides.getOrDefault(tier, ""), InsomniaMobLoot.CATEGORY);
    }

    /**
     * Rolls the tier's drops through Core and drops them owner-only like the built-in roll. ECHO_SHARD hits keep the
     * rolling-window limit: the reduced chance is applied as a second check (same total odds) and the amount is capped.
     */
    private void dropCoreLoot(EntityDeathEvent event, InsomniaMobService.MobMeta meta, InsomniaMobService.Tier tier, long now) {
        Location location = event.getEntity().getLocation();
        Player ownerPlayer = Bukkit.getPlayer(meta.owner());
        // Mob loot rule: what drops is the tier's own table, how good only the tier's level (never the owner's luck).
        ms.core.api().loot().mobs().markRolled(event.getEntity());
        var context = Vystorm.vystorm_core.loot.RollContext.of(location)
                .withSelf(InsomniaMobLoot.tableId(tier.id()))
                .withSource(ms.plugin.getName());
        var result = ms.core.api().loot().rolls().forMob(ms.lootId(tier.id()), context, ms.lootLevel(tier.id()),
                Vystorm.vystorm_core.loot.MobLoot.Rank.COMMON).random(ms.random).roll();
        List<String> problems = new ArrayList<>(result.problems());
        // Extra parts of other plugins (VystormItems monster drops), rolled with the same level; owner-only like the rest.
        var kill = new Vystorm.vystorm_core.loot.MobLoot.Kill(event.getEntity(), event.getEntity().getType().getKey().getKey(),
                ms.lootLevel(tier.id()), Vystorm.vystorm_core.loot.MobLoot.Rank.COMMON, ownerPlayer, ms.plugin.getName());
        for (ItemStack extra : ms.core.api().loot().mobs().extras(ms.plugin, kill, problems::add)) {
            Item item = event.getEntity().getWorld().dropItemNaturally(location, extra);
            ms.core.setNbt(item, InsomniaMobService.TAG_DROP_OWNER, meta.owner().toString());
            item.setPickupDelay(10);
        }
        String shardRef = InsomniaMobLoot.itemRef(Material.ECHO_SHARD);
        for (var hit : result.hits()) {
            int amount = hit.amount();
            if (hit.item().equalsIgnoreCase(shardRef) || hit.item().equalsIgnoreCase("echo_shard")) {
                double multiplier = ms.shardRewards.chance(meta.owner(), now, ms.config.shardWindowMillis(),
                        ms.config.shardCapPerWindow(), ms.config.shardDiminishingAfter());
                if (multiplier <= 0 || (multiplier < 1.0 && ms.random.nextDouble() >= multiplier)) continue;
                amount = Math.min(amount, Math.max(0, ms.config.shardCapPerWindow() - ms.shardRewards.count(meta.owner(), now, ms.config.shardWindowMillis())));
                if (amount == 0) continue;
                for (int i = 0; i < amount; i++) ms.shardRewards.awarded(meta.owner(), now);
            }
            var drop = new Vystorm.vystorm_core.loot.LootResult.Hit(hit.item(), amount, hit.rarity(), hit.tier(), hit.probability(),
                    hit.table(), hit.entry(), hit.enchantLevel(), hit.enchantSeed(), hit.pity());
            List<ItemStack> stacks;
            try {
                stacks = ms.core.api().loot().rolls().create(drop);
            } catch (RuntimeException failure) {
                problems.add("Unresolved loot item " + hit.item() + ": " + failure.getMessage());
                continue;
            }
            for (ItemStack stack : stacks) {
                Item item = event.getEntity().getWorld().dropItemNaturally(location, stack);
                ms.core.setNbt(item, InsomniaMobService.TAG_DROP_OWNER, meta.owner().toString());
                item.setPickupDelay(10);
            }
        }
        if (!problems.isEmpty() && now >= ms.nextLootWarningAt) {
            ms.nextLootWarningAt = now + 60_000L;
            ms.plugin.getLogger().warning("Nightmare mob loot problems: " + String.join("; ", problems));
        }
    }
}
