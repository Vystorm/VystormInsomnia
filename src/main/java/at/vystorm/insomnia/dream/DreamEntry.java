package at.vystorm.insomnia.dream;

import at.vystorm.insomnia.InsomniaFlags.Key;

import Vystorm.vystorm_core.worlds.*;
import at.vystorm.insomnia.dream.world.DreamLayout;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.data.type.Bed;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.ItemStack;

import java.util.*;

/** Entering and leaving a dream: the dream world's spec, the request at the bed, the way in and the safe way back. Server thread only. */
final class DreamEntry {
    private final DreamService s;

    DreamEntry(DreamService s) { this.s = s; }

    WorldSpec worldSpec() {
        VisitPolicy policy = VisitPolicy.builder().gameMode(GameMode.ADVENTURE).invulnerable(false)
                .lockInventory(true).fullFood(true).cooldownSeconds(s.config.dreamCooldownSeconds())
                .isolateExperience(true).allowCommands("dream", "wake", "dreamloot")
                .blockRegionKinds(s.config.dreamBlockedRegionKinds())
                .toolKit(player -> Map.of(0, exitTool(player))).returnTo(this::safeReturn).build();
        return WorldSpec.builder(s.worldId, s.config.dreamWorldName(), s.generator)
                .layoutHash(s.generator.layout().layoutHash())
                .environment(World.Environment.NORMAL).autoSave(false).lockWeather(true).time(6000)
                .gameRule(s.api.compat().gameplay().booleanGameRule("DO_DAYLIGHT_CYCLE", "ADVANCE_TIME"), false).gameRule(s.api.compat().gameplay().booleanGameRule("DO_MOB_SPAWNING", "SPAWN_MOBS"), false)
                .gameRule(GameRule.MOB_GRIEFING, false).difficulty(Difficulty.NORMAL).borderSize(2 * Math.max(Math.abs(s.generator.layout().bounds().minX()), Math.abs(s.generator.layout().bounds().maxX())) + 32)
                .spawn(new SpawnPoint(s.generator.layout().safeSpawn().x() + .5, s.generator.layout().safeSpawn().y(), s.generator.layout().safeSpawn().z() + .5, 0, 0))
                .region(RegionSpec.square("dream", "insomnia_dream", 100, Math.max(Math.abs(s.generator.layout().bounds().minX()), Math.abs(s.generator.layout().bounds().maxX())) + 16, Set.of("insomnia", "dream"), Map.of("safe", true)))
                .protect(Protection.EDITS, Protection.WEATHER, Protection.TIME_SKIP, Protection.HUNGER, Protection.PORTALS,
                        Protection.ENTITY_INTERACT, Protection.ITEM_PICKUP)
                .visibility(Visibility.NONE).policy(policy).hooks(s.new DreamHooks()).build();
    }

    private Location safeReturn(Player player, Location origin) {
        if (origin == null || origin.getWorld() == null) return null;
        DreamService.DreamVisit visit = s.active.get(player.getUniqueId());
        DreamService.PendingEntry pending = s.pendingEntries.get(player.getUniqueId());
        Location selectedBed = visit != null ? visit.bed : pending == null ? null : pending.bed();
        if (safeFeet(origin)) return origin;
        if (selectedBed != null && safeBed(selectedBed)) {
            Location base = selectedBed.clone().subtract(0, 1, 0);
            for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) {
                Location candidate = base.clone().add(x, 0, z);
                if (safeFeet(candidate)) return candidate;
            }
        }
        return origin.getWorld().getSpawnLocation();
    }

    boolean safeBed(Location feet) {
        return feet != null && feet.getWorld() != null && s.safeDayBed(feet.clone().subtract(0, 1, 0).getBlock());
    }

    private boolean safeFeet(Location feet) {
        if (feet == null || feet.getWorld() == null) return false;
        Block at = feet.getBlock();
        return at.isPassable() && at.getRelative(0, 1, 0).isPassable() && at.getRelative(0, -1, 0).getType().isSolid();
    }

    private ItemStack exitTool(Player player) {
        ItemStack sword = new ItemStack(Material.IRON_SWORD);
        var meta = sword.getItemMeta();
        if (meta != null) {
            s.api.compat().platform().displayName(meta, net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer.legacySection()
                    .deserialize(s.config.messages().text(player, "dream.exit_tool")));
            sword.setItemMeta(meta);
        }
        return sword;
    }

    /** Entry command; Core remains the authority for regions, recovery state, cooldown and durable admission. */
    public void enter(Player player) { s.enter(player, true); }

    public void enter(Player player, boolean deliberate) {
        if(s.active.containsKey(player.getUniqueId())) { s.showDungeons(player); return; }
        if (!s.enabled) { s.tell(player, s.config.dreamEnabled() ? "dream.disabled" : at.vystorm.insomnia.command.InsomniaCommand.OFF); return; }
        if (!s.fatigue.ready(player.getUniqueId())) { s.tell(player, "data_loading"); return; }
        // Fatigue off: it never rises, so a player below the entry fatigue could never dream (0.31.1).
        if (!s.config.fatigueEnabled() && s.fatigue.admissionFatigue(player.getUniqueId()) < s.config.dreamMinimumFatigue()) { s.needs(player, "fatigue.enabled"); return; }
        if (player.getGameMode() != GameMode.SURVIVAL) { s.tell(player, "dream.survival_only"); return; }
        if (s.activity.inCombat(player.getUniqueId(), System.currentTimeMillis())) { s.tell(player, "dream.in_combat"); return; }
        if (s.api.worldGenerator().worlds().visits().inVisit(player.getUniqueId()) || s.api.worldGenerator().worlds().visits().hasSnapshot(player.getUniqueId())) { s.tell(player, "dream.recovery_pending"); return; }
        if (s.fatigue.admissionFatigue(player.getUniqueId()) < s.config.dreamMinimumFatigue()) { s.tell(player, "dream.not_tired", "fatigue", Math.round(s.fatigue.admissionFatigue(player.getUniqueId()))); return; }
        String worldName = player.getWorld().getName();
        if (player.getWorld().getEnvironment() != World.Environment.NORMAL || s.api.worldGenerator().worlds().managed(player.getWorld())) { s.tell(player, "dream.world_denied"); return; }
        List<String> allowed = s.config.dreamAllowedWorlds();
        if (!allowed.isEmpty() && allowed.stream().noneMatch(s -> s.equalsIgnoreCase(worldName))) { s.tell(player, "dream.world_denied"); return; }
        Location bed = s.nearbySafeBed(player);
        if (bed == null) return;
        Location bedBlock = bed.clone().subtract(0, 1, 0);
        if (deliberate ? s.config.deniedOrTell(Key.DREAM_WORLD, player, bedBlock)
                : s.config.deniedAt(Key.DREAM_WORLD, player, bedBlock)) return;
        if (player.getItemOnCursor() != null && !s.api.compat().gameplay().isEmpty(player.getItemOnCursor())) { s.tell(player, "dream.clear_cursor"); return; }
        if (s.api.compat().inventory().top(player.getOpenInventory()).getType() == org.bukkit.event.inventory.InventoryType.CRAFTING) {
            for (ItemStack item : s.api.compat().inventory().top(player.getOpenInventory()).getContents()) if (item != null && !s.api.compat().gameplay().isEmpty(item)) { s.tell(player, "dream.clear_crafting"); return; }
        }
        final DreamLayout.BlockPos arrival = s.generator.layout().safeSpawn();
        World target = s.world == null ? null : s.world.world();
        if (target == null) { s.tell(player, "dream.disabled"); return; }
        double f = s.fatigue.admissionFatigue(player.getUniqueId());
        long duration = DreamService.durationMillis(f, s.config.dreamMinimumFatigue(), s.config.dreamMaxDurationFatigue(),
                s.config.dreamMinDurationMillis(), s.config.dreamMaxDurationMillis());
        try {
            if (!s.pouch.readyForVisit(player.getUniqueId())) { s.tell(player, "dream.pouch_recovery"); return; }
        }
        catch (RuntimeException failure) {
            s.plugin.getLogger().warning("Dream entry refused because reward storage is unavailable for " + player.getUniqueId() + ": " + failure.getMessage());
            s.tell(player, "dream.storage_unavailable"); return;
        }
        long now = System.currentTimeMillis();
        if (s.pendingEntries.containsKey(player.getUniqueId())) return;
        s.pendingEntries.put(player.getUniqueId(), new DreamService.PendingEntry(now, duration, bed.clone(), s.sleep.qualityAt(player),
                player.isSleeping() ? player.getBedLocation().clone() : null, s.sleep.bedSession(player.getUniqueId()),
                s.sleep.wakingOnRecovery(player.getUniqueId())));
        Location targetSpawn = new Location(target, arrival.x() + 0.5, arrival.y(), arrival.z() + 0.5);
        if (player.isSleeping()) {
            if (!s.stopNap(player)) player.wakeup(false);
            at.vystorm.insomnia.Threads.next(player, () -> requestEnter(player, targetSpawn));
        } else requestEnter(player, targetSpawn);
    }

    private void requestEnter(Player player, Location targetSpawn) {
        if (!player.isOnline() || player.isDead() || !s.pendingEntries.containsKey(player.getUniqueId())) return;
        VisitResult result;
        try { result = s.api.worldGenerator().worlds().visits().enter(player, s.worldId, targetSpawn); }
        catch (RuntimeException failure) { resumeRefusedBed(player); s.plugin.getLogger().warning("Dream entry failed: " + failure.getMessage()); s.tell(player, "dream.entry_failed"); return; }
        if (!result.ok()) {
            resumeRefusedBed(player);
            s.tell(player, switch (result) {
                case ALREADY, PENDING_RECOVERY -> "dream.recovery_pending";
                case BLOCKED_REGION, WRONG_TARGET -> "dream.world_denied";
                case SNAPSHOT_FAILED -> "dream.storage_unavailable";
                case NO_WORLD -> "dream.disabled";
                case COOLDOWN -> "dream_wait";
                default -> "dream.entry_failed";
            });
            return;
        }
        // Core enters asynchronously after the durable snapshot; hooks bind the visit on arrival.
    }

    private void resumeRefusedBed(Player player) {
        var request = s.pendingEntries.remove(player.getUniqueId());
        if (request == null || request.occupied() == null || !player.isOnline() || player.isDead()
                || player.getWorld() != request.occupied().getWorld() || player.getLocation().distanceSquared(request.occupied()) > 16
                || !s.safeDayBed(request.occupied().getBlock()) || s.inDream(player.getUniqueId())
                || s.api.worldGenerator().worlds().visits().hasSnapshot(player.getUniqueId())) return;
        s.restoringBed.add(player.getUniqueId());
        try {
            if (player.sleep(request.occupied(), false)) s.sleep.resumeBed(player, request.rest(), request.wakeFully());
        } finally { s.restoringBed.remove(player.getUniqueId()); }
    }

    Location nearbySafeBed(Player player) {
        if (player.isSleeping()) {
            Block occupied = player.getBedLocation().getBlock();
            String problem = s.bedProblem(occupied);
            if (problem != null) { s.tell(player, problem); return null; }
            return DreamService.bedFoot(occupied).getLocation().add(0.5, 1, 0.5);
        }
        Location here = player.getLocation(); Block best = null; double distance = 10.0;
        String problem = "dream.bed_required";
        for (int x = -3; x <= 3; x++) for (int y = -3; y <= 3; y++) for (int z = -3; z <= 3; z++) {
            Block candidate = here.getBlock().getRelative(x, y, z);
            if (!(candidate.getBlockData() instanceof Bed bedData) || bedData.getPart() != Bed.Part.FOOT) continue;
            double d = candidate.getLocation().distanceSquared(here);
            if (d > 9.0) continue;
            String obstruction = s.bedProblem(candidate);
            if (obstruction != null) { problem = obstruction; continue; }
            if (d <= 9.0 && d < distance) { best = candidate; distance = d; }
        }
        if (best == null) { s.tell(player, problem); return null; }
        return best.getLocation().add(0.5, 1, 0.5);
    }

    void interruptedWake(Player player, boolean fell) {
        s.wake(player, ExitReason.PLUGIN);
        s.tell(player, fell ? "dream_void" : "dream_hit");
        s.tell(player, "dream_return", "count", s.pendingRewards(player));
    }

    public void wake(Player player, ExitReason reason) {
        if (s.stopNap(player)) return;
        var visit = s.api.worldGenerator().worlds().visits().visit(player.getUniqueId()).orElse(null);
        if (visit == null || !s.worldId.equals(visit.worldId())) { s.tell(player, "dream.not_visiting"); return; }
        s.api.worldGenerator().worlds().visits().exit(player, reason);
    }
}
