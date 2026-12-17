package at.vystorm.insomnia.dream;

import at.vystorm.insomnia.InsomniaFlags.Key;

import Vystorm.vystorm_core.API;
import Vystorm.vystorm_core._coreMethods.eventRegulator.EventStage;
import Vystorm.vystorm_core._coreMethods.eventRegulator.EventStages;
import Vystorm.vystorm_core.item.RewardPouch;
import Vystorm.vystorm_core.worlds.*;
import at.vystorm.insomnia.config.InsomniaConfig;
import at.vystorm.insomnia.dream.world.DreamLayout;
import at.vystorm.insomnia.dream.world.DreamWorldGenerator;
import at.vystorm.insomnia.service.ActivityService;
import at.vystorm.insomnia.service.FatigueService;
import at.vystorm.insomnia.service.SleepService;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.data.type.Bed;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.nio.charset.StandardCharsets;
import java.util.*;

/** Bounded Insomnia content and visit lifecycle for the Core-managed Traumweite. Server-thread only. */
public final class DreamService implements Listener {
    /** Internal part of this class, see {@link DreamEntry}; made on first use (stateless, a second copy from a race does no harm). */
    private DreamEntry entryPart;
    DreamEntry entry() {
        DreamEntry h = entryPart;
        if (h == null) entryPart = h = new DreamEntry(this);
        return h;
    }
    /** Internal part of this class, see {@link DreamWeekly}; made on first use (stateless, a second copy from a race does no harm). */
    private DreamWeekly weekliesPart;
    DreamWeekly weeklies() {
        DreamWeekly h = weekliesPart;
        if (h == null) weekliesPart = h = new DreamWeekly(this);
        return h;
    }
    /** Internal part of this class, see {@link DreamSharing}; made on first use (stateless, a second copy from a race does no harm). */
    private DreamSharing sharingPart;
    DreamSharing sharing() {
        DreamSharing h = sharingPart;
        if (h == null) sharingPart = h = new DreamSharing(this);
        return h;
    }
    /** Internal part of this class, see {@link DreamRewards}; made on first use (stateless, a second copy from a race does no harm). */
    private DreamRewards rewardsPart;
    DreamRewards rewards() {
        DreamRewards h = rewardsPart;
        if (h == null) rewardsPart = h = new DreamRewards(this);
        return h;
    }
    /** Internal part of this class, see {@link DreamNightmares}; made on first use (stateless, a second copy from a race does no harm). */
    private DreamNightmares nightmaresPart;
    DreamNightmares nightmares() {
        DreamNightmares h = nightmaresPart;
        if (h == null) nightmaresPart = h = new DreamNightmares(this);
        return h;
    }
    final Plugin plugin;
    final API api;
    final InsomniaConfig config;
    final FatigueService fatigue;
    final ActivityService activity;
    final SleepService sleep;
    final String worldId;
    private final Map<UUID, Nap> naps = new java.util.concurrent.ConcurrentHashMap<>();
    final Set<UUID> restoringBed = java.util.concurrent.ConcurrentHashMap.newKeySet();
    public boolean restoringBed(UUID id) { return restoringBed.contains(id); }
    final Map<UUID, PendingEntry> pendingEntries = new java.util.concurrent.ConcurrentHashMap<>();
    final Map<UUID, DreamVisit> active = new java.util.concurrent.ConcurrentHashMap<>();
    final Map<String, PendingReward> pendingRewards = java.util.Collections.synchronizedMap(new LinkedHashMap<>());
    final Set<String> warnedClaims = java.util.concurrent.ConcurrentHashMap.newKeySet();
    final NamespacedKey mobKey;
    final NamespacedKey ownerKey;
    final NamespacedKey visitKey;
    final DreamWorldGenerator generator;
    ManagedWorld world;
    RewardPouch pouch;
    DreamQuestStore quests;

    /** The dream quest ledger, null while dream quests are not set up. */
    public DreamQuestStore quests() { return quests; }
    private long nextRewardRetry;
    boolean enabled;
    boolean spawningWave;
    final DreamCompanions companions = new DreamCompanions();
    /** Weekly nightmare challenge board ({@code data/weekly-nightmare.yml}); null while the challenge is off. */
    WeeklyNightmare.Board weekly;

    public DreamService(Plugin plugin, API api, InsomniaConfig config, FatigueService fatigue, ActivityService activity, SleepService sleep) {
        this.plugin = plugin; this.api = api; this.config = config; this.fatigue = fatigue; this.activity = activity; this.sleep = sleep;
        this.worldId = config.dreamWorldId();
        mobKey = new NamespacedKey(plugin, "dream_mob"); ownerKey = new NamespacedKey(plugin, "dream_owner");
        visitKey = new NamespacedKey(plugin, "dream_visit");
        generator = new DreamWorldGenerator(config.dreamWorldSeed(), config.dreamDecorationDensity(), config.dreamAmbientLight(), config.dreamSkyIslandDensity(), config.dreamNaturalAccentDensity(), config.dreamNaturalObjectDensity(), config.dreamDungeonsEnabled());
    }

    /** Opens durable storage before making the world available; on any failure the feature stays disabled. */
    public boolean enable() {
        try {
            pouch = api.loot().pouches().open(plugin, api, config.dreamPouchNamespace());
            quests = new DreamQuestStore(api.data().versioned().open(plugin, api,
                    "data", "dream-quests.json", DreamQuestStore.Data.class, 1, Map.of(), DreamQuestStore.Data::new));
        } catch (Exception failure) {
            plugin.getLogger().severe("Dream rewards disabled safely: " + failure.getClass().getSimpleName() + ": " + failure.getMessage());
            pouch = null;
            return false;
        }
        for (DreamQuestStore.Earned earned : quests.pending()) {
            ItemStack[] items = earned.items().stream()
                    .map(e -> new ItemStack(Material.valueOf(e.material()), e.amount())).toArray(ItemStack[]::new);
            pendingRewards.put(earned.receipt(), new PendingReward(earned.player(), earned.receipt(), earned.dungeon(), items, earned));
        }
        if (!config.dreamEnabled()) return false;
        // The dream realm is a plugin world made at runtime; Folia cannot do that (one console line, naps still work)
        if (!Vystorm.vystorm_core.schedule.TaskGroup.supports(Vystorm.vystorm_core.schedule.TaskGroup.ServerFeature.RUNTIME_WORLDS)) {
            Vystorm.vystorm_core.schedule.TaskGroup.unsupported(plugin, Vystorm.vystorm_core.schedule.TaskGroup.ServerFeature.RUNTIME_WORLDS, "The dream realm");
            return false;
        }
        weeklies().loadWeekly();
        try {
            WorldSpec spec = entry().worldSpec();
            world = api.worldGenerator().worlds().register(plugin, spec);
            if (world == null || world.world() == null) throw new IllegalStateException("Core did not load the managed dream world");
            // Six bounded arrival chunks stay available through the short transfer delay.
            // Holding only these plugin-owned tickets prevents async loads expiring before the next master tick.
            for (DreamLayout.Tower tower : generator.layout().towers())
                world.world().addPluginChunkTicket(tower.arrival().x() >> 4, tower.arrival().z() >> 4, plugin);
            placePuzzleMarkers(world.world(), generator.layout());
            // One startup-only pass repairs tagged encounter entities left in a saved chunk by an older run.
            for (Entity entity : world.world().getEntities()) if (isDreamMob(entity)) removeMob(entity);
            enabled = true;
            return true;
        } catch (Exception failure) {
            plugin.getLogger().severe("Dream Realm disabled safely: " + failure.getClass().getSimpleName() + ": " + failure.getMessage());
            if (world != null && world.world() != null) world.world().removePluginChunkTickets(plugin);
            api.worldGenerator().worlds().release(plugin);
            world = null;
            return false;
        }
    }






    public boolean enabled() { return enabled; }
    /** A daytime nap (bed allowed by Insomnia although vanilla says "not possible now"). */
    public boolean napping(UUID id) { return naps.containsKey(id); }
    public boolean inDream(UUID id) { return active.containsKey(id) || api.worldGenerator().worlds().visits().inVisit(id) && api.worldGenerator().worlds().visits().visit(id).map(v -> worldId.equals(v.worldId())).orElse(false); }

    public void enter(Player player) { entry().enter(player); }

    public void enter(Player player, boolean deliberate) { entry().enter(player, deliberate); }



    Location nearbySafeBed(Player player) { return entry().nearbySafeBed(player); }


    public void wake(Player player, ExitReason reason) { entry().wake(player, reason); }

    public int pendingRewards(Player player) { return pouch == null ? 0 : pouch.pending(player.getUniqueId()); }

    public RewardPouch.ClaimResult claim(Player player) { return rewards().claim(player); }
    public static String claimMessage(RewardPouch.ClaimResult result) { return DreamRewards.claimMessage(result); }


    /**
     * Once a second. Folia (2026-12): the bed check of a nap and the work of a dream visit read the blocks around the
     * player, so they run on the player's own thread ({@link at.vystorm.insomnia.Threads#on}); on Paper at once, in
     * the same order as before. Only the bookkeeping (who left, reward retries, stale entries) stays here.
     */
    public void tick(long now) {
        for (UUID id : List.copyOf(naps.keySet())) {
            Player player = Bukkit.getPlayer(id);
            if (player == null) { naps.remove(id); continue; }
            at.vystorm.insomnia.Threads.on(player, () -> napTick(player));
        }
        if (!pendingRewards.isEmpty() && now >= nextRewardRetry) {
            nextRewardRetry = now + 5_000L;
            for (PendingReward reward : List.copyOf(pendingRewards.values())) rewards().credit(reward);
        }
        if (!enabled) return;
        pendingEntries.entrySet().removeIf(entry -> {
            if (now - entry.getValue().requestedAt < 10_000L) return false;
            Player player = Bukkit.getPlayer(entry.getKey());
            if (player != null) tell(player, "dream.entry_failed");
            return true;
        });
        for (var entry : active.entrySet().toArray(Map.Entry[]::new)) {
            UUID id = (UUID) entry.getKey(); DreamVisit visit = (DreamVisit) entry.getValue();
            Player player = Bukkit.getPlayer(id);
            if (player == null) continue; // Core's QUIT hook will close session.
            at.vystorm.insomnia.Threads.on(player, () -> visitTick(player, visit, now));
        }
    }

    /** One napper's second, on his thread: the nap ends when he is no longer asleep in a safe bed. */
    void napTick(Player player) {
        Nap nap = naps.get(player.getUniqueId());
        if (nap == null) return;   // ended before his thread got to it
        if (player.isDead() || !player.getWorld().equals(nap.origin.getWorld()) || !entry().safeBed(nap.bed)
                || !player.isSleeping() || !config.daytimeBedSleepEnabled()) stopNap(player);
    }

    /** One dreamer's second, on his thread. */
    private void visitTick(Player player, DreamVisit visit, long now) {
        {
            if (active.get(player.getUniqueId()) != visit) return;   // woke up before his thread got to it
            if (player.getLocation().getY() < DreamWorldGenerator.MIN_Y - 4) { entry().interruptedWake(player, true); return; }
            long remaining = visit.deadline - (visit.stalledAt == 0 ? now : visit.stalledAt);
            if (remaining <= 0) { tell(player, "dream.waking"); wake(player, ExitReason.PLUGIN); return; }
            for (int warning : config.dreamWarningSeconds()) {
                long boundary = warning * 1000L;
                if (remaining <= boundary && visit.warned.add(warning)) tell(player, "dream.time_warning", "seconds", warning);
            }
            if (now >= visit.nextHud) {
                visit.nextHud = now + 1_000L;
                updateTimeBar(player, visit, remaining);
            }
            TowerTransfer.Result transfer = visit.tower.tick(player, now, towerAllowed(visit, player, now), config.dreamTowerCooldownMillis());
            if (transfer == TowerTransfer.Result.ARRIVED) {
                tell(player, "dream.tower_arrived", "side", visit.tower.side() == 0 ? "A" : "B");
                if (config.dreamTowerEffects()) player.playSound(player.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, .8f, .65f);
            } else if (transfer == TowerTransfer.Result.MISDIRECTED) {
                wake(player, ExitReason.PLUGIN); return;
            } else if (transfer == TowerTransfer.Result.FAILED || transfer == TowerTransfer.Result.REFUSED) tell(player, "dream.tower_failed");
            if (visit.nightmareStarted && !visit.nightmareDone) nightmares().advanceNightmare(visit, player, now);
        }
    }

    void placePuzzleMarkers(World world, DreamLayout layout) {
        for (DreamLayout.Dungeon dungeon : layout.dungeons()) {
            for (int i = 0; i < dungeon.puzzleAnchors().size(); i++) {
                DreamLayout.BlockPos anchor = dungeon.puzzleAnchors().get(i);
                Material marker = switch (dungeon.type()) {
                    case CLOUD_RUINS -> i == 0 ? Material.MOSS_BLOCK : Material.GLOWSTONE;
                    case CRYSTAL_VAULT -> i == 0 ? Material.AMETHYST_BLOCK : Material.BUDDING_AMETHYST;
                    case NIGHTMARE_KEEP -> i == 0 ? Material.POLISHED_BLACKSTONE_BRICKS : Material.SOUL_SOIL;
                };
                world.getBlockAt(anchor.x(), anchor.y() - 1, anchor.z()).setType(marker, false);
            }
            if (dungeon.type() == DreamLayout.DungeonType.CLOUD_RUINS) {
                DreamLayout.BlockPos reward = dungeon.reward();
                world.getBlockAt(reward.x(), reward.y() - 1, reward.z()).setType(Material.GOLD_BLOCK, false);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        if (pouch != null) pouch.reconnected(event.getPlayer());
        for (var activeEntry : active.entrySet()) for (UUID mobId : activeEntry.getValue().mobs) {
            Entity mob = Bukkit.getEntity(mobId);
            if (mob != null && mob.isValid() && !activeEntry.getKey().equals(event.getPlayer().getUniqueId())) event.getPlayer().hideEntity(plugin, mob);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onBedEnter(PlayerBedEnterEvent event) {
        if (!config.daytimeBedSleepEnabled() || event.useBed() == Event.Result.DENY || event.getBedEnterResult() != PlayerBedEnterEvent.BedEnterResult.NOT_POSSIBLE_NOW
                || event.getBed().getWorld().getEnvironment() != World.Environment.NORMAL) return;
        if (!fatigue.ready(event.getPlayer().getUniqueId()) || fatigue.fatigue(event.getPlayer().getUniqueId()) < config.dreamMinimumFatigue()) return;
        if (!safeDayBed(event.getBed())) return;
        try {
            if (!api.area().regions().flag(event.getBed().getLocation(), "interact", true)) return;
        } catch (RuntimeException unavailable) { return; }
        if (config.deniedOrTell(Key.DAY_NAPS, event.getPlayer(), event.getBed().getLocation())) return;
        event.setUseBed(Event.Result.ALLOW);
        Player sleeper = event.getPlayer();
        UUID id = sleeper.getUniqueId();
        Block foot = bedFoot(event.getBed());
        naps.put(id, new Nap(sleeper.getLocation().clone(), foot.getLocation().add(.5, 1, .5), sleeper.getPose(), api.compat().gameplay().hasFixedPose(sleeper),sleeper.isSleepingIgnored()));
        at.vystorm.insomnia.Threads.next(sleeper, () -> {
            Player player = Bukkit.getPlayer(id);
            if (player == null || !naps.containsKey(id)) return;
            if (event.useBed() == Event.Result.DENY || !player.isSleeping()) { stopNap(player); return; }
            player.setSleepingIgnored(true);
            sleep.start(player, System.currentTimeMillis());
            tell(player, "dream.napping");
        });
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onNapLeave(PlayerBedLeaveEvent event) {
        if (!naps.containsKey(event.getPlayer().getUniqueId())) return;
        if (!event.getPlayer().isDead() && entry().safeBed(naps.get(event.getPlayer().getUniqueId()).bed)
                && at.vystorm.insomnia.compat.paper26.BedLeaveOrigin.automaticDaylightWake()) {
            event.setCancelled(true);
            return;
        }
        Nap nap=naps.remove(event.getPlayer().getUniqueId());
        if(nap!=null)event.getPlayer().setSleepingIgnored(nap.sleepingIgnored);
        sleep.stop(event.getPlayer(), true);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBedChoice(PlayerBedEnterEvent event) {
        if (enabled && !config.sleepDialogEnabled() && fatigue.ready(event.getPlayer().getUniqueId())
                && fatigue.fatigue(event.getPlayer().getUniqueId()) >= config.dreamMinimumFatigue()
                && canOfferDream(event.getPlayer(), event.getBed())) tell(event.getPlayer(), "dream.choice");
    }

    public boolean canOfferDream(Player player, Block bed) {
        return !config.deniedAt(Key.DREAM_WORLD, player, bedFoot(bed).getLocation());
    }

    static Block bedFoot(Block block) {
        return block.getBlockData() instanceof Bed data && data.getPart() == Bed.Part.HEAD
                ? block.getRelative(data.getFacing().getOppositeFace()) : block;
    }

    boolean safeDayBed(Block bedBlock) {
        return bedProblem(bedBlock) == null;
    }

    String bedProblem(Block bedBlock) {
        Block foot = bedFoot(bedBlock);
        if (!(foot.getBlockData() instanceof Bed bed) || bed.getPart() != Bed.Part.FOOT) return "dream.bed_required";
        Block head = foot.getRelative(bed.getFacing());
        if (!(head.getBlockData() instanceof Bed other) || other.getPart() != Bed.Part.HEAD) return "dream.bed_required";
        if (!foot.getRelative(0, -1, 0).getType().isSolid() || !head.getRelative(0, -1, 0).getType().isSolid()) return "bed_support";
        return foot.getRelative(0, 1, 0).isPassable() && foot.getRelative(0, 2, 0).isPassable()
                && head.getRelative(0, 1, 0).isPassable() && head.getRelative(0, 2, 0).isPassable() ? null : "bed_space";
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        DreamVisit visit = active.get(event.getPlayer().getUniqueId());
        if (visit == null || event.getTo() == null || !worldId.equals(visit.worldId)
                || world == null || !event.getTo().getWorld().equals(world.world())) return;
        for (DreamLayout.Dungeon dungeon : generator.layout().dungeons()) {
            if(near(event.getTo(),dungeon.entry(),6) && visit.announced.add(dungeon.id()))
                tell(event.getPlayer(),"dream.hint_"+dungeon.type().name().toLowerCase(Locale.ROOT));
            if (dungeon.side() != visit.tower.side() || dungeon.type() != DreamLayout.DungeonType.CLOUD_RUINS || visit.claimed.contains(dungeon.id())) continue;
            int progress = visit.progress.getOrDefault(dungeon.id(), 0);
            if (progress >= dungeon.puzzleAnchors().size()) continue;
            DreamLayout.BlockPos anchor = dungeon.puzzleAnchors().get(progress);
            if (near(event.getTo(), anchor, 2.2)) {
                visit.progress.put(dungeon.id(), progress + 1);
                tell(event.getPlayer(), "dream.cloud_waypoint", "step", progress + 1, "total", dungeon.puzzleAnchors().size());
                if (progress + 1 == dungeon.puzzleAnchors().size()) tell(event.getPlayer(), "dream.cloud_ready");
            }
        }
        nightmares().startNightmareIfNear(visit, event.getPlayer(), event.getTo());
    }

    /**
     * The events several Vystorm plugins handle go through Core's stages, so Core decides when these run.
     * PROTECT: no PvP in the dream, dream mobs fight only their own party. ACT: the tower button and the dungeon
     * markers consume the click (also a click Bukkit delivers as cancelled, as before). FINISH: a hit that would
     * kill, judged by the final damage, wakes the dreamer instead; dream mobs leave no drops whatever was added.
     * OBSERVE: a nap ends on damage or a teleport that really happened; dying in the dream wakes.
     */
    public void handleSharedEvents(EventStages stages) {
        stages.handle(plugin, PlayerInteractEvent.class, EventStage.ACT, true, this::onInteract);
        stages.handle(plugin, EntityDamageByEntityEvent.class, EventStage.PROTECT, this::onEntityDamage);
        stages.handle(plugin, EntityDamageEvent.class, EventStage.FINISH, this::onDamage);
        stages.handle(plugin, EntityDamageEvent.class, EventStage.OBSERVE, this::onNapDamage);
        stages.handle(plugin, EntityDeathEvent.class, EventStage.FINISH, true, this::onMobDeath);
        stages.handle(plugin, PlayerDeathEvent.class, EventStage.OBSERVE, true, this::onDeath);
        stages.handle(plugin, PlayerTeleportEvent.class, EventStage.OBSERVE, this::onNapTeleport);
    }

    /** Stage ACT, also for cancelled clicks; registered in {@link #handleSharedEvents}. */
    public void onInteract(PlayerInteractEvent event) {
        Player player = event.getPlayer(); DreamVisit visit = active.get(player.getUniqueId());
        if (event.getHand() != EquipmentSlot.HAND || visit == null || event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getClickedBlock() == null
                || world == null || !event.getClickedBlock().getWorld().equals(world.world())) return;
        Block clicked = event.getClickedBlock();
        for (DreamLayout.Tower tower : generator.layout().towers()) {
            DreamLayout.BlockPos button = tower.button();
            if (clicked.getX() != button.x() || clicked.getY() != button.y() || clicked.getZ() != button.z()) continue;
            event.setCancelled(true);
            long now = System.currentTimeMillis();
            TowerTransfer.Result result = visit.tower.request(player, tower, now, towerAllowed(visit, player, now), config.dreamTowerDelayMillis());
            tell(player, result == TowerTransfer.Result.WAITING ? "dream.tower_departing" : "dream.tower_unavailable");
            if (result == TowerTransfer.Result.WAITING && config.dreamTowerEffects()) player.playSound(player.getLocation(), Sound.BLOCK_BEACON_ACTIVATE, .5f, 1.3f);
            return;
        }
        for (DreamLayout.Dungeon dungeon : generator.layout().dungeons()) {
            if (dungeon.side() != visit.tower.side()) continue;
            boolean cloudReward = dungeon.type() == DreamLayout.DungeonType.CLOUD_RUINS && sameBlock(clicked, dungeon.reward());
            if (visit.claimed.contains(dungeon.id()) || (!isMarker(dungeon, clicked) && !cloudReward)) continue;
            if (dungeon.type() == DreamLayout.DungeonType.CRYSTAL_VAULT) {
                int progress = visit.progress.getOrDefault(dungeon.id(), 0);
                if (progress >= dungeon.puzzleAnchors().size()) {
                    if (sameBlock(clicked, dungeon.puzzleAnchors().getLast())) nightmares().completeDungeon(visit, player, dungeon);
                    event.setCancelled(true); return;
                }
                DreamLayout.BlockPos expected = dungeon.puzzleAnchors().get(progress);
                if (sameBlock(clicked, expected)) {
                    progress++;
                    visit.progress.put(dungeon.id(), progress);
                    player.playSound(clicked.getLocation(), "minecraft:block.amethyst_block.chime", 0.9f, 1.1f + progress * 0.1f);
                    if (progress == dungeon.puzzleAnchors().size()) nightmares().completeDungeon(visit, player, dungeon);
                    else tell(player, "dream.crystal_progress", "step", progress, "total", dungeon.puzzleAnchors().size());
                } else {
                    visit.progress.put(dungeon.id(), 0);
                    tell(player, "dream.crystal_reset");
                }
                event.setCancelled(true); return;
            }
            if (dungeon.type() == DreamLayout.DungeonType.CLOUD_RUINS) {
                DreamLayout.BlockPos reward = dungeon.reward();
                if (progressComplete(visit, dungeon) && sameBlock(clicked, reward)) nightmares().completeDungeon(visit, player, dungeon);
                else tell(player, progressComplete(visit, dungeon) ? "dream.reward_marker" : "dream.cloud_need_waypoints");
                event.setCancelled(true); return;
            }
        }
        if (event.getItem() != null && api.worldGenerator().worlds().visits().isTool(event.getItem())) event.setCancelled(true);
    }

    private boolean towerAllowed(DreamVisit visit, Player player, long now) {
        return enabled && active.get(player.getUniqueId()) == visit && visit.deadline > now
                && world != null && world.world().equals(player.getWorld())
                && !(visit.nightmareStarted && !visit.nightmareDone)
                && !activity.inCombat(player.getUniqueId(), now)
                && api.worldGenerator().worlds().visits().visit(player.getUniqueId()).map(coreVisit -> coreVisit.phase() == Visit.Phase.ACTIVE).orElse(false);
    }

    boolean isMarker(DreamLayout.Dungeon dungeon, Block clicked) {
        for (DreamLayout.BlockPos anchor : dungeon.puzzleAnchors()) if (sameBlock(clicked, anchor)) return true;
        return false;
    }

    private boolean progressComplete(DreamVisit visit, DreamLayout.Dungeon dungeon) {
        return visit.progress.getOrDefault(dungeon.id(), 0) >= dungeon.puzzleAnchors().size();
    }

    /** Stage FINISH, registered in {@link #handleSharedEvents}. */
    public void onDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player) || !active.containsKey(player.getUniqueId()) || world == null || !player.getWorld().equals(world.world())) return;
        if (event.getCause() == EntityDamageEvent.DamageCause.VOID
                || event.getFinalDamage() >= player.getHealth() + player.getAbsorptionAmount()) {
            event.setCancelled(true);
            entry().interruptedWake(player, event.getCause() == EntityDamageEvent.DamageCause.VOID);
        }
    }

    /** Stage PROTECT, registered in {@link #handleSharedEvents}. */
    public void onEntityDamage(EntityDamageByEntityEvent event) {
        if (event.getEntity() instanceof Player victim && world != null && victim.getWorld().equals(world.world())
                && playerAttacker(event.getDamager()) != null && !playerAttacker(event.getDamager()).equals(victim)) {
            event.setCancelled(true);
            return;
        }
        if (isDreamMob(event.getEntity())) {
            UUID owner = mobOwner(event.getEntity());
            Player attacker = playerAttacker(event.getDamager());
            if (attacker == null || !sharing().shares(owner, attacker.getUniqueId())) event.setCancelled(true);
        } else if (event.getEntity() instanceof Player victim && world != null && victim.getWorld().equals(world.world()) && isDreamMobAttacker(event.getDamager())) {
            UUID owner = mobOwner(projectileShooter(event.getDamager()));
            if (!sharing().shares(owner, victim.getUniqueId())) event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onTarget(EntityTargetLivingEntityEvent event) {
        if (!isDreamMob(event.getEntity())) return;
        UUID owner = mobOwner(event.getEntity());
        if (!(event.getTarget() instanceof Player target) || !sharing().shares(owner, target.getUniqueId())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onSpawn(CreatureSpawnEvent event) {
        if (world != null && event.getLocation().getWorld().equals(world.world()) && !spawningWave) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onExperience(PlayerExpChangeEvent event) {
        if (inDream(event.getPlayer().getUniqueId())) event.setAmount(0);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onProjectile(ProjectileLaunchEvent event) {
        Entity shooter = projectileShooter(event.getEntity());
        if (!isDreamMob(shooter)) return;
        UUID owner = mobOwner(shooter);
        DreamVisit visit = active.get(owner);
        if (visit == null) { event.getEntity().remove(); return; }
        visit.projectiles.removeIf(id -> Bukkit.getEntity(id) == null);
        if (visit.projectiles.size() >= 128) { event.getEntity().remove(); return; }
        visit.projectiles.add(event.getEntity().getUniqueId());
        for (Player viewer : Bukkit.getOnlinePlayers()) if (!sharing().shares(owner, viewer.getUniqueId())) viewer.hideEntity(plugin, event.getEntity());
    }

    /** Stage FINISH, also for a cancelled death; registered in {@link #handleSharedEvents}. */
    public void onMobDeath(EntityDeathEvent event) {
        if (!isDreamMob(event.getEntity())) return;
        event.getDrops().clear(); event.setDroppedExp(0);
        UUID owner = mobOwner(event.getEntity());
        String sessionId = event.getEntity().getPersistentDataContainer().get(visitKey, PersistentDataType.STRING);
        DreamVisit visit = owner == null ? null : active.get(owner);
        if (visit != null && visit.sessionId.equals(sessionId) && visit.mobs.remove(event.getEntity().getUniqueId())) {
            if(event.getEntity().getKiller() != null && sharing().shares(owner, event.getEntity().getKiller().getUniqueId())) visit.waveKills++;
            else {
                visit.waveSpawned = Math.max(visit.waveKills, visit.waveSpawned - 1);
                Player host = Bukkit.getPlayer(owner);
                if (host != null) tell(host, "wave_replacement");
            }
            nightmares().reportWave(owner, visit);
        }
        removeMob(event.getEntity());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) { stopNap(event.getPlayer()); cleanup(event.getPlayer().getUniqueId(), true); }
    /** Stage OBSERVE, also for a cancelled death; registered in {@link #handleSharedEvents}. */
    public void onDeath(PlayerDeathEvent event) { if (world != null && event.getEntity().getWorld().equals(world.world())) wake(event.getEntity(), ExitReason.PLUGIN); }




    public void retryWave(Player player) { nightmares().retryWave(player); }









    public List<String> questActions(Player player) { return rewards().questActions(player); }

    public List<String> questLines(Player player) { return rewards().questLines(player); }

    public void quest(Player player, String action) { rewards().quest(player, action); }


    public static long durationMillis(double fatigue, double minimumFatigue, double maximumFatigue, long minimumMillis, long maximumMillis) {
        double ratio = Math.clamp((fatigue - minimumFatigue) / Math.max(1.0, maximumFatigue - minimumFatigue), 0.0, 1.0);
        return minimumMillis + Math.round((maximumMillis - minimumMillis) * ratio);
    }
    public static String stableSessionId(UUID player, long visitStartedAt, String worldId) {
        String source = player + ":" + visitStartedAt + ":" + worldId;
        return UUID.nameUUIDFromBytes(source.getBytes(StandardCharsets.UTF_8)).toString();
    }
    public static String stableClaimId(String sessionId, String dungeonId) { return sessionId + ":" + dungeonId; }
    boolean isDreamMob(Entity entity) { return entity != null && entity.getPersistentDataContainer().has(mobKey, PersistentDataType.BYTE); }
    UUID mobOwner(Entity entity) { try { return UUID.fromString(entity.getPersistentDataContainer().get(ownerKey, PersistentDataType.STRING)); } catch (RuntimeException ignored) { return null; } }
    private static Player playerAttacker(Entity entity) { return entity instanceof Player p ? p : entity instanceof Projectile p && p.getShooter() instanceof Player shooter ? shooter : null; }
    private boolean isDreamMobAttacker(Entity entity) { return isDreamMob(projectileShooter(entity)); }
    private static Entity projectileShooter(Entity entity) {
        return entity instanceof Projectile projectile && projectile.getShooter() instanceof Entity shooter ? shooter : entity;
    }
    void removeMob(Entity entity) { if (entity != null && entity.isValid()) entity.remove(); }

    private void updateTimeBar(Player player, DreamVisit visit, long remaining) {
        if (visit.timeBar == null) return;
        String time = DreamTimeBar.timeText(remaining);
        String title = config.messages() == null ? "Dream time: " + time
                : config.messages().text(player, "dream.time_bar", "time", time);
        visit.timeBar.update(remaining, title);
    }

    private void cleanup(UUID id, boolean finishSleep) {
        sharing().endBonds(id);
        DreamVisit visit = active.remove(id);
        if (visit != null && visit.timeBar != null) visit.timeBar.close();
        if (finishSleep) { Player player = Bukkit.getPlayer(id); if (player != null) sleep.stop(player, true); }
        if (visit != null) {
            visit.tower.cancel();
            Set<UUID> owned = new HashSet<>(visit.mobs); owned.addAll(visit.projectiles);
            for (UUID mob : owned) { Entity entity = Bukkit.getEntity(mob); if (entity != null) removeMob(entity); }
        }
        pendingEntries.remove(id);
    }

    private static boolean sameBlock(Block block, DreamLayout.BlockPos pos) { return block.getX() == pos.x() && block.getY() == pos.y() - 1 && block.getZ() == pos.z(); }
    static boolean near(Location location, DreamLayout.BlockPos pos, double radius) {
        return location.getWorld() != null && location.getBlockX() - pos.x() <= radius && pos.x() - location.getBlockX() <= radius
                && location.getBlockZ() - pos.z() <= radius && pos.z() - location.getBlockZ() <= radius
                && Math.abs(location.getY() - pos.y()) <= 2.5;
    }
    static Location blockLocation(World world, DreamLayout.BlockPos pos) { return new Location(world, pos.x() + 0.5, pos.y(), pos.z() + 0.5); }
    DreamLayout.Dungeon dungeon(DreamLayout.DungeonType type, int side) { return generator.layout().dungeons().stream().filter(d -> d.type() == type && d.side() == side).findFirst().orElse(null); }
    // ---- shared dreams ----



    public List<String> companionNames(Player viewer, boolean joining) { return sharing().companionNames(viewer, joining); }

    public void invite(Player host, String name) { sharing().invite(host, name); }

    public void join(Player player, String name) { sharing().join(player, name); }

    public void leaveShared(Player player) { sharing().leaveShared(player); }


    public List<String> sharedWith(UUID id) { return sharing().sharedWith(id); }

    // ---- weekly nightmare challenge ------------------------------------------------------------------------









    /** {@code /dream weekly}: this week's modifiers, the time left and the five fastest clears. */
    public void weekly(Player player) {
        if (!config.dreamWeeklyEnabled()) { tell(player, at.vystorm.insomnia.command.InsomniaCommand.OFF); return; }
        if (!config.dreamEnabled()) { needs(player, "dream.enabled"); return; }
        if (!enabled || !config.dreamWeeklyEnabled() || weekly == null) { tell(player, "weekly.disabled"); return; }
        weeklyLines(player).forEach(player::sendMessage);
    }

    public boolean hasKeep() { return weeklies().hasKeep(); }

    public List<String> weeklyLines(Player player) { return weeklies().weeklyLines(player); }

    void tell(Player player, String key, Object... args) { player.sendMessage(config.message(player, key, args)); }
    /** The feature itself is on but needs the switch {@code path}, which is off (0.31.1). */
    void needs(Player player, String path) { player.sendMessage(config.needs(player, path)); }

    void showDungeons(Player player) {
        for(var dungeon:generator.layout().dungeons()) {
            String name=config.messages().text(player,"dream.name_"+dungeon.type().name().toLowerCase(Locale.ROOT));
            tell(player,"dream.dungeon_direction","name",name,"x",dungeon.entry().x(),"y",dungeon.entry().y(),"z",dungeon.entry().z());
        }
    }

    public void shutdown() {
        shutdown(true);
    }

    private void shutdown(boolean closeRewards) {
        for (UUID id : List.copyOf(naps.keySet())) { Player player = Bukkit.getPlayer(id); if (player != null) stopNap(player); }
        naps.clear();
        enabled = false;
        for (UUID id : active.keySet().toArray(UUID[]::new)) cleanup(id, true);
        pendingEntries.clear();
        World loadedWorld = world == null ? null : world.world();
        if (loadedWorld != null) {
            for (Entity entity : loadedWorld.getEntities()) if (isDreamMob(entity)) removeMob(entity);
            loadedWorld.removePluginChunkTickets(plugin);
        }
        api.worldGenerator().worlds().release(plugin);
        active.clear(); world = null;
        if (closeRewards) { pendingRewards.clear(); pouch = null; }
    }

    /** Applies safe policy changes after Insomnia's validated config reload. */
    public void reload() {
        if (!config.dreamEnabled()) { shutdown(false); return; }
        if (!enabled || world == null) { enable(); return; }
        if (!generator.matchesConfiguration(config.dreamWorldSeed(), config.dreamDecorationDensity(), config.dreamAmbientLight(), config.dreamSkyIslandDensity(), config.dreamNaturalAccentDensity(), config.dreamNaturalObjectDensity(), config.dreamDungeonsEnabled()))
            plugin.getLogger().warning("Dream world seed/decoration changes require a server restart; active geometry remains unchanged.");
        try {
            world = api.worldGenerator().worlds().reconfigure(plugin, entry().worldSpec());
            if (!config.dreamWeeklyEnabled() || weekly == null) weeklies().loadWeekly();
        } catch (RuntimeException failure) {
            plugin.getLogger().warning("Dream Realm policy reload rejected; existing Core policy remains active: " + failure.getMessage());
        }
    }

    final class DreamHooks implements VisitHooks {
        @Override public void arrived(Player player, Visit visit) {
            PendingEntry request = pendingEntries.remove(player.getUniqueId());
            if (request == null) { api.worldGenerator().worlds().visits().exit(player, ExitReason.PLUGIN); return; }
            String sessionId = stableSessionId(player.getUniqueId(), visit.startedAt(), visit.worldId());
            DreamVisit state = new DreamVisit(sessionId, visit.worldId(), System.currentTimeMillis() + request.duration, request.bed);
            active.put(player.getUniqueId(), state);
            if (!sleep.startDream(player, System.currentTimeMillis(), request.quality)) { api.worldGenerator().worlds().visits().exit(player, ExitReason.PLUGIN); return; }
            state.timeBar = new DreamTimeBar(player, request.duration);
            updateTimeBar(player, state, request.duration);
            tell(player, "dream.entered", "minutes", Math.max(1, request.duration / 60_000L));
            if (rewards().questAvailable(player) && !quests.progress(player.getUniqueId()).finished()) rewards().showQuest(player);
            tell(player, "dream_navigation");
        }

        @Override public void leaving(Player player, Visit visit, ExitReason reason) {
            try { sleep.stop(player, true); }
            finally { cleanup(player.getUniqueId(), false); }
        }

        @Override public Location respawn(Player player, Visit visit) { return generator.layout().safeSpawn() == null || world == null ? null : blockLocation(world.world(), generator.layout().safeSpawn()); }
    }

    boolean stopNap(Player player) {
        Nap nap = naps.remove(player.getUniqueId());
        if (nap == null) return false;
        player.setSleepingIgnored(nap.sleepingIgnored);
        if (player.isSleeping()) player.wakeup(false);
        sleep.stop(player, true);
        return true;
    }

    /** Stage OBSERVE, registered in {@link #handleSharedEvents}. */
    public void onNapDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player player) stopNap(player);
    }
    /** Stage OBSERVE, registered in {@link #handleSharedEvents}. */
    public void onNapTeleport(PlayerTeleportEvent event) { stopNap(event.getPlayer()); }
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onNapSneak(PlayerToggleSneakEvent event) { if (event.isSneaking()) stopNap(event.getPlayer()); }
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCombust(EntityCombustEvent event) { if (isDreamMob(event.getEntity())) event.setCancelled(true); }

    record Nap(Location origin, Location bed, Pose pose, boolean fixed, boolean sleepingIgnored) {}
    record PendingEntry(long requestedAt, long duration, Location bed, double quality, Location occupied,
                                at.vystorm.insomnia.model.SleepSession rest, boolean wakeFully) {}
    record PendingReward(UUID player, String claimId, String dungeon, ItemStack[] items, DreamQuestStore.Earned earned) {
        String sessionId() { int split = claimId.lastIndexOf(':'); return split <= 0 ? claimId : claimId.substring(0, split); }
    }
    /** Inner (not static) so that it can hand Core's compat parts to the tower transfer. */
    final class DreamVisit {
        final String sessionId, worldId; long deadline; long stalledAt; int spawnAttempts; final Location bed;
        DreamTimeBar timeBar;
        final TowerTransfer tower = new TowerTransfer(api.compat().platform(), api.compat().gameplay());
        final Map<String,Integer> progress = new HashMap<>(); final Set<String> claimed = new HashSet<>(), announced = new HashSet<>();
        final Set<Integer> warned = new HashSet<>(); final Set<UUID> mobs = new HashSet<>(), projectiles = new HashSet<>();
        List<WeeklyNightmare.Modifier> modifiers = List.of();
        long nextHud, nextSpawnRetry, nightmareStartedAt; int nightmareWave, waveExpected, waveSpawned, waveKills; boolean nightmareStarted, nightmareDone;
        DreamVisit(String sessionId, String worldId, long deadline, Location bed) { this.sessionId=sessionId; this.worldId=worldId; this.deadline=deadline; this.bed=bed; }
    }
}
