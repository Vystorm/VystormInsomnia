package at.vystorm.insomnia;

import Vystorm.vystorm_core._parsersDebuggerEtc.debugger.DebugMessages;
import Vystorm.vystorm_core.API;
import Vystorm.vystorm_core.CoreApi;
import at.vystorm.insomnia.api.InsomniaApi;
import at.vystorm.insomnia.command.InsomniaCommand;
import at.vystorm.insomnia.command.DreamCommand;
import at.vystorm.insomnia.config.InsomniaConfig;
import at.vystorm.insomnia.core.CoreBridge;
import at.vystorm.insomnia.core.TickGuard;
import at.vystorm.insomnia.dream.DreamService;
import at.vystorm.insomnia.integration.BloodMoonIntegration;
import at.vystorm.insomnia.integration.CityClaimIntegration;
import at.vystorm.insomnia.listener.GameplayListener;
import at.vystorm.insomnia.service.ActivityService;
import at.vystorm.insomnia.service.CampfireRestService;
import at.vystorm.insomnia.service.FatigueService;
import at.vystorm.insomnia.service.HallucinationService;
import at.vystorm.insomnia.service.InsomniaMobService;
import at.vystorm.insomnia.service.MicrosleepService;
import at.vystorm.insomnia.service.PersistenceService;
import at.vystorm.insomnia.service.RestedBonusService;
import at.vystorm.insomnia.service.SleepQualityService;
import at.vystorm.insomnia.service.SleepService;
import at.vystorm.insomnia.service.SleepDebtReminderService;
import at.vystorm.insomnia.service.StimulantService;
import at.vystorm.insomnia.service.VisibilityLocks;
import at.vystorm.insomnia.storage.PlayerFileStore;
import at.vystorm.insomnia.storage.StorageSettings;
import at.vystorm.insomnia.ui.FatigueHud;
import at.vystorm.insomnia.ui.FatigueOverview;
import at.vystorm.insomnia.ui.FatiguePanel;
import at.vystorm.insomnia.ui.InsomniaMenu;
import at.vystorm.insomnia.ui.InsomniaWeb;
import at.vystorm.insomnia.ui.Messages;
import org.bukkit.entity.Player;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;
import Vystorm.vystorm_core.schedule.TaskGroup;

import java.util.List;

final class FullMode implements VystormInsomniaPlugin.Mode {
    private final JavaPlugin plugin;

    FullMode(JavaPlugin plugin) {
        this.plugin = plugin;
    }
    /** Oldest supported Core: the first one that offers every service through its managers. */
    static final String MIN_CORE_VERSION = VystormInsomniaPlugin.MIN_CORE_VERSION;

    /** The Core hub; set first thing in onEnable, right after the version gate. */
    private API api;
    private CoreBridge core;
    private InsomniaConfig config;
    private PersistenceService persistence;
    /** Core's hand-off sections (MySQL storage on a Core with player-handoff); null otherwise. */
    private at.vystorm.insomnia.core.InsomniaHandoff handoff;
    private ActivityService activity;
    private FatigueService fatigue;
    private SleepService sleep;
    private StimulantService stimulants;
    private HallucinationService hallucinations;
    private MicrosleepService microsleep;
    private InsomniaMobService mobs;
    private RestedBonusService rested;
    private CampfireRestService campfire;
    private SleepDebtReminderService debtReminders;
    /** 0.33.0 effects: the shared calm rules, the Watcher, Afterimages and Second wind. */
    private at.vystorm.insomnia.service.EffectBudget effectBudget;
    private at.vystorm.insomnia.service.WatcherService watchers;
    private at.vystorm.insomnia.service.SecondWindService secondWind;
    private CityClaimIntegration city;
    private BloodMoonIntegration bloodMoon;
    /** The single master runtime timer (AGENTS.md); closed on disable. */
    private TaskGroup runtime;
    private long nextDirtyFlushAt;
    private TickGuard tickGuard;
    private VisibilityLocks visibility;
    private Messages messages;
    /** Client-mod HUD (fatigue bars, stage toasts). */
    private FatigueHud hud;
    /** Web page in Core's web UI; null when it could not be registered. */
    private InsomniaWeb web;
    private DreamService dreams;
    /** Time acceleration instead of the vanilla night skip; restores the gamerule on disable. */
    private at.vystorm.insomnia.sleep.SleepAccelerator accelerator;

    @Override
    public void onEnable() {
        API hub = requiredCoreApiAvailable() ? CoreApi.api().orElse(null) : null;
        if (hub == null) {
            DebugMessages.high("[VystormInsomnia/VystormInsomniaPlugin] Vystorm Core " + safeCoreVersion()
                    + " is unavailable or too old; VystormInsomnia needs Core " + MIN_CORE_VERSION + " or newer and will be disabled.");
            plugin.getServer().getPluginManager().disablePlugin(plugin);
            return;
        }
        api = hub;
        api.admin().updates().spigot(plugin, 140006);

        try {
            runtime = api.tasks().of(plugin, "runtime");
            Threads.use(runtime);
            core = new CoreBridge(api);
            if (!api.compat().server().hasDialogs())
                plugin.getLogger().info("Native dialogs unavailable; Insomnia menus and sleep choices use clickable chat.");
            tickGuard = new TickGuard(core::high, 60_000L);
            plugin.saveDefaultConfig();
            messages = new Messages(api.lang().register(plugin));
            config = new InsomniaConfig(plugin, api.data().yaml());
            config.personalVolume(p -> api.settings().prefs().number(plugin, p, "hallucination_volume", 100));
            config.bindMessages(messages);
            config.bindFlags(InsomniaFlags.register(api, plugin, messages.lang()));

            persistence = createPersistence(api);
            if (persistence == null) {
                plugin.getServer().getPluginManager().disablePlugin(plugin);
                return;
            }
            persistence.loadStorage();
            activity = new ActivityService(config);
            fatigue = new FatigueService(config, persistence, activity);

            fatigue.bindHistory(core);
            city = CityClaimIntegration.detect(plugin, core, config);
            bloodMoon = BloodMoonIntegration.detect(plugin, core, config);
            SleepQualityService sleepQuality = new SleepQualityService(config, city, bloodMoon);

            rested = new RestedBonusService(config, fatigue, activity);
            mobs = new InsomniaMobService(plugin, config, core, fatigue, bloodMoon, city);
            stimulants = new StimulantService(config, core, fatigue);
            stimulants.updateCoffeeRecipe(plugin);
            sleep = new SleepService(config, fatigue, persistence, sleepQuality, rested, stimulants, mobs);
            fatigue.bindSleepService(sleep);
            try {
                counts = new at.vystorm.insomnia.service.SleepCounts(api.data().versioned().open(plugin, api,
                        at.vystorm.insomnia.service.SleepCounts.FOLDER, at.vystorm.insomnia.service.SleepCounts.FILE,
                        at.vystorm.insomnia.service.SleepCounts.Data.class, at.vystorm.insomnia.service.SleepCounts.SCHEMA,
                        java.util.Map.of(), at.vystorm.insomnia.service.SleepCounts.Data::new), config::rankingsEnabled);
                sleep.counts(counts);
            } catch (Exception unreadable) {
                core.high("Nights and dreams are not counted (data/sleep-counts.json could not be opened): " + unreadable);
            }
            dreams = new DreamService(plugin, api, config, fatigue, activity, sleep);
            if (dreams.enable()) core.mid("Dream Realm enabled with Core-managed durable visits and rewards");
            startHandoff();
            visibility = new VisibilityLocks(plugin);
            hallucinations = new HallucinationService(plugin, config, core, fatigue, sleep, visibility);
            microsleep = new MicrosleepService(plugin, config, core, fatigue, sleep, activity, visibility);
            effectBudget = new at.vystorm.insomnia.service.EffectBudget();
            java.util.function.Predicate<Player> calmVisuals =
                    player -> api.settings().prefs().bool(plugin, player, at.vystorm.insomnia.sleep.SleepDialog.CALM_VISUALS, false);
            java.util.function.Predicate<java.util.UUID> away = id -> dreams.inDream(id) || dreams.napping(id) || microsleep.isActive(id);
            watchers = new at.vystorm.insomnia.service.WatcherService(plugin, core, config);
            secondWind = new at.vystorm.insomnia.service.SecondWindService(config, fatigue, away);
            microsleep.connect(effectBudget, calmVisuals);
            microsleep.awayWhen(id -> dreams.inDream(id) || dreams.napping(id));
            secondWind.waitWhile(id -> {
                var verdict = effectBudget.verdict(id, System.currentTimeMillis(), at.vystorm.insomnia.api.InsomniaStage.SLEEP_DEPRIVATION,
                        effectBudget.containerOpen(id), activity.inCombat(id, System.currentTimeMillis()));
                return verdict == at.vystorm.insomnia.service.EffectRules.Verdict.CALM || verdict == at.vystorm.insomnia.service.EffectRules.Verdict.BUSY
                        || verdict == at.vystorm.insomnia.service.EffectRules.Verdict.COMBAT;
            });
            watchers.cues(config::cue);
            var afterimages = new at.vystorm.insomnia.service.AfterimageService(plugin, core, config);
            afterimages.cues(config::cue);
            hallucinations.connect(activity, effectBudget, afterimages, watchers,
                    microsleep, secondWind, calmVisuals, away);
            campfire = new CampfireRestService(config, fatigue, sleep, activity, api.compat().platform());
            campfire.busyWhen(microsleep::isActive);
            debtReminders = new SleepDebtReminderService(config, fatigue,
                    player -> api.settings().prefs().bool(plugin, player, SleepDebtReminderService.PREFERENCE, true),
                    id -> dreams.inDream(id) || dreams.napping(id) || microsleep.isActive(id));

            mobs.cleanupOrphans();
            watchers.cleanupOrphans();
            Threads.eachPlayer(player -> {
                microsleep.restoreAfterCrash(player);
                fatigue.load(player, System.currentTimeMillis());
                activity.join(player);
                effectBudget.calm(player.getUniqueId(), System.currentTimeMillis());
            });

            GameplayListener gameplay = new GameplayListener(
                    plugin, api, config, fatigue, activity, sleep, stimulants, hallucinations, microsleep, mobs, rested, visibility);
            plugin.getServer().getPluginManager().registerEvents(gameplay, plugin);
            gameplay.effects(effectBudget, watchers);
            gameplay.handleBlockEvents(api.priority().stages());
            gameplay.handleSharedEvents(api.priority().stages());
            plugin.getServer().getPluginManager().registerEvents(dreams, plugin);
            dreams.handleSharedEvents(api.priority().stages());
            accelerator = new at.vystorm.insomnia.sleep.SleepAccelerator(plugin, api, config, messages);
            accelerator.waitingForRest(sleep::wakingOnRecovery);
            accelerator.awayWhen(player -> config.accelerationIgnoresAfk()
                    && activity.locallyAfk(player.getUniqueId(), System.currentTimeMillis(), config.localAfkThresholdMillis()));
            var sleepNotes = new at.vystorm.insomnia.service.SleepNotes(config::sleepMessages,
                    at.vystorm.insomnia.service.SleepNotes.coreActionBar(api),
                    line -> runtime.later(3L, () -> { if (plugin.isEnabled()) line.run(); }));
            sleep.notes(sleepNotes);
            accelerator.notes(sleepNotes);
            accelerator.apply();
            plugin.getServer().getPluginManager().registerEvents(accelerator, plugin);
            at.vystorm.insomnia.sleep.SleepDialog sleepDialog = new at.vystorm.insomnia.sleep.SleepDialog(
                    plugin, api, config, messages, accelerator, dreams, fatigue);
            sleepDialog.notes(sleepNotes);
            plugin.getServer().getPluginManager().registerEvents(sleepDialog, plugin);
            hud = new FatigueHud(plugin, api.web().clientUi(), messages, fatigue, config::restedDurationMillis);
            hud.enabledWhen(config::clientHudEnabled);
            plugin.getServer().getPluginManager().registerEvents(hud, plugin);
            gameplay.stageToasts(hud::stageChanged);

            InsomniaMenu menu = new InsomniaMenu(plugin, api, messages, fatigue, sleep, rested, this::reloadRuntimeConfig);
            menu.enabledWhen(config::menuEnabled);
            InsomniaCommand command = new InsomniaCommand(config, fatigue, sleep, hallucinations, mobs, rested, this::reloadRuntimeConfig, menu);
            command.importPreflight(this::importPreflight);
            FatigueOverview overview = new FatigueOverview(plugin, api, messages, fatigue, sleep, rested, campfire);
            overview.enabledWhen(config::adminToolsEnabled);
            overview.menu(menu);
            menu.context(command::contextLines);
            menu.dreams(new at.vystorm.insomnia.ui.DreamMenu(plugin, api, messages, dreams, config, menu));
            menu.overview(overview);
            command.overview(overview);
            command.campfire(campfire);
            try {
                overview.registerPlayerMenu(config);
                core.mid("Fatigue entry registered in the Core player menu");
            } catch (RuntimeException failure) {
                core.high("Player menu entry could not be registered: " + failure);
            }

            registerCommands(command, new DreamCommand(dreams, messages));

            plugin.getServer().getServicesManager().register(InsomniaApi.class, fatigue, plugin, ServicePriority.Normal);
            try {
                InsomniaPlaceholders.register(api.placeholders(), plugin, messages.lang(), config, fatigue, sleep, rested);
            } catch (RuntimeException failure) {
                core.high("Placeholders could not be registered: " + failure);
            }
            applyRankings();
            if (config.webPageEnabled()) try {
                InsomniaWeb page = new InsomniaWeb(plugin, api.web(), messages, fatigue, sleep, rested, config::stageThresholds);
                page.register();
                plugin.getServer().getPluginManager().registerEvents(page, plugin);
                web = page;
            } catch (RuntimeException failure) {
                core.high("Web page could not be registered: " + failure);
            }
            try {
                FatiguePanel panel = new FatiguePanel(plugin, api, messages, fatigue, sleep, rested);
                panel.enabledWhen(config::menuEnabled);
                menu.register(panel, web);
                if (config.tutorialEnabled()) api.registerTutorial(plugin);
            } catch (RuntimeException failure) {
                api.debug().messages().high("[VystormInsomnia/VystormInsomniaPlugin] Could not register the menu and settings with Core", failure);
            }
            try {
                sleepDialog.registerSettings();
            } catch (RuntimeException failure) {
                core.high("Sleep settings could not be registered: " + failure);
            }
            try {
                InsomniaConfigEditor.register(plugin, api.settings().config(), messages.lang(), this::reloadRuntimeConfig);
            } catch (RuntimeException failure) {
                api.debug().messages().high("[VystormInsomnia/VystormInsomniaPlugin] Config editor registration failed", failure);
            }

            logConfigWarnings();
            nextDirtyFlushAt = System.currentTimeMillis() + config.dirtyFlushSeconds() * 1000L;
            runtime.timer(20L, 20L, this::runtimeTick);
            core.mid("Enabled; city=" + city.available() + ", bloodMoon=" + bloodMoon.available());
        } catch (RuntimeException failure) {
            if (core != null) core.high("Bootstrap failed: " + failure.getClass().getSimpleName() + ": " + failure.getMessage());
            api.debug().messages().high("[VystormInsomnia/VystormInsomniaPlugin] VystormInsomnia start failed: " + failure.getMessage());
            plugin.getServer().getPluginManager().disablePlugin(plugin);
        }
    }

    /** YAML by default; MySQL on Core's shared pool when storage.type is mysql. null = refuse to start. */
    private void importPreflight(org.bukkit.command.CommandSender sender) {
        try {
            var records = PlayerFileStore.exists(plugin.getDataFolder().toPath())
                    ? List.copyOf(PlayerFileStore.open(plugin, api).readAll()) : List.<at.vystorm.insomnia.storage.PlayerRecord>of();
            var settings = config.storage();
            var database = api.database();
            database.sharedReady().thenApplyAsync(source -> {
                var store = new at.vystorm.insomnia.storage.SqlPlayerStore(database, source.orElseThrow(),
                        settings.tablePrefix(), settings.serverId(), "preflight");
                try { return store.preflight(records); }
                catch (java.sql.SQLException failure) { throw new java.util.concurrent.CompletionException(failure); }
            }).whenComplete((plan, failure) -> runtime.now(() -> {
                if (failure != null) sender.sendMessage(config.message(sender, "dream.storage_unavailable"));
                else sender.sendMessage(config.message(sender, "import_plan", "missing", plan.missing(), "existing", plan.existing()));
            }));
        } catch (Exception failure) {
            sender.sendMessage(config.message(sender, "dream.storage_unavailable"));
        }
    }

    private PersistenceService createPersistence(API api) {
        StorageSettings storage = config.storage();
        java.util.concurrent.Callable<PlayerFileStore> files = () -> PlayerFileStore.open(plugin, api);
        if (!storage.mysql()) return new PersistenceService(plugin, core, files);
        return PersistenceService.mysql(plugin, core, files, storage, api.database().sharedReady(),
                task -> {
                    try { if (plugin.isEnabled()) runtime.now(task); }
                    catch (IllegalStateException closed) { /* plugin is being disabled */ }
                },
                reason -> {
                    api.debug().messages().high("[VystormInsomnia/VystormInsomniaPlugin] MySQL storage unavailable (" + reason
                            + "); VystormInsomnia is disabled so no player data is written elsewhere.");
                    plugin.getServer().getPluginManager().disablePlugin(plugin);
                });
    }

    private void logConfigWarnings() {
        for (String warning : stimulants.warnings()) core.high(warning);
        for (String warning : mobs.warnings()) core.high(warning);
    }

    static boolean requiredCoreApiAvailable() {
        try {
            if (!CoreApi.atLeast(MIN_CORE_VERSION)) return false;
            return true;
        } catch (LinkageError tooOld) {
            return false;
        }
    }

    /** /insomnia, /dream, /wake and /dreamloot through Core's command system (see InsomniaCommands). */
    private void registerCommands(InsomniaCommand command, DreamCommand dreamCommand) {
        for (var spec : at.vystorm.insomnia.command.InsomniaCommands.specs(command, dreamCommand, config))
            api.command().register(plugin, messages.lang(), spec);
    }

    static String safeCoreVersion() {
        try { return CoreApi.version(); } catch (LinkageError tooOld) { return "< 0.11.0"; }
    }

    static boolean hasClass(String name, ClassLoader loader) {
        try {
            Class.forName(name, false, loader);
            return true;
        } catch (ClassNotFoundException | LinkageError missing) {
            return false;
        }
    }

    private void runtimeTick() {
        long now = System.currentTimeMillis();
        if (dreams != null) tickGuard.run("dreams", now, () -> dreams.tick(now));
        tickGuard.run("stimulants", now, () -> stimulants.tick(now));
        tickGuard.run("sleep", now, () -> sleep.tick(now));
        tickGuard.run("fatigue", now, () -> fatigue.tick(now));
        tickGuard.run("rested", now, () -> rested.tick(now));
        tickGuard.run("campfire", now, () -> campfire.tick(now));
        tickGuard.run("debt-reminders", now, () -> debtReminders.tick(now));
        tickGuard.run("hallucinations", now, () -> hallucinations.tick(now));
        tickGuard.run("microsleep", now, () -> microsleep.tick(now));
        if (secondWind != null) tickGuard.run("second-wind", now, () -> secondWind.tick(now));
        tickGuard.run("mobs", now, () -> mobs.tick(now));
        if (hud != null) tickGuard.run("hud", now, hud::tick);
        if (web != null) tickGuard.run("web", now, () -> web.tick(now));
        tickGuard.run("quit-saves", now, () -> persistence.flushPending(now));
        if (now >= nextDirtyFlushAt) {
            nextDirtyFlushAt = now + config.dirtyFlushSeconds() * 1000L;
            tickGuard.run("persistence", now, () -> persistence.flushDirty(fatigue.states()));
            if (counts != null) tickGuard.run("sleep-counts", now, counts::flush);
        }
    }

    /** Nights slept and dreams (0.32.0); null when data/sleep-counts.json could not be opened. */
    private at.vystorm.insomnia.service.SleepCounts counts;

    /**
     * {@code sleep:nights} and {@code sleep:dreams} for Vystorm Boards and placeholders, only on a Core with the
     * capability {@code placeholder-rankings} (0.67.0); on an older Core nothing happens. At start and after every
     * reload, so {@code rankings.enabled}, {@code sleep.enabled} and {@code dream.enabled} apply without a restart.
     */
    private void applyRankings() {
        if (api == null || config == null) return;
        boolean has;
        try { has = CoreApi.has("placeholder-rankings"); } catch (RuntimeException | LinkageError old) { has = false; }
        InsomniaPlaceholders.rankings(api.placeholders(), plugin, has, config.rankingsEnabled(), config.sleepEnabled(), config.dreamEnabled(),
                counts, messages == null ? null : messages.lang(), core == null ? null : core::high);
    }

    /** @throws IllegalArgumentException when the new configuration is invalid; the old one then stays active */
    public void reloadRuntimeConfig() {
        var listed = at.vystorm.insomnia.command.InsomniaCommands.visibility(config);
        try {
            config.reload();
        } catch (IllegalArgumentException invalid) {
            plugin.getLogger().severe("Reload rejected, previous configuration stays active (no file was changed): " + invalid.getMessage());
            throw invalid;
        }
        stimulants.reload();
        stimulants.updateCoffeeRecipe(plugin);
        mobs.reload();
        if (dreams != null) dreams.reload();
        if (accelerator != null) accelerator.apply();
        if (messages != null) messages.reload();
        applyRankings();
        logConfigWarnings();
        nextDirtyFlushAt = System.currentTimeMillis() + config.dirtyFlushSeconds() * 1000L;
        // Tab completion asks the switches live; a changed switch only needs the players' command lists sent again.
        if (api != null && !listed.equals(at.vystorm.insomnia.command.InsomniaCommands.visibility(config))) api.command().refresh();
        core.mid("Configuration reloaded");
    }

    /**
     * MySQL storage on a Core with {@code player-handoff}: fatigue and the dream quest chapter follow the player through
     * Core's hand-off (fenced by Core's lock epoch); without it the row claims work as before.
     */
    private void startHandoff() {
        if (persistence.synchronous()) return;
        try {
            if (!Vystorm.vystorm_core.CoreApi.has("player-handoff")) return;
            FatigueService states = fatigue;
            DreamService dreamService = dreams;
            handoff = new at.vystorm.insomnia.core.InsomniaHandoff(plugin, core, persistence,
                    id -> states.state(id).map(at.vystorm.insomnia.storage.PlayerRecord::of).orElse(null),
                    () -> dreamService == null ? null : dreamService.quests());
            persistence.handoff(handoff);
        } catch (RuntimeException | LinkageError failure) {
            handoff = null;
            core.high("Core hand-off unavailable, keeping the row claims: " + failure);
        }
    }

    @Override
    public void onDisable() {
        if (handoff != null) handoff.saveNow(plugin); // first: Paper disables plugins before it kicks players on a stop
        Threads.use(null);
        if (runtime != null) runtime.close();
        if (stimulants != null) org.bukkit.Bukkit.removeRecipe(new org.bukkit.NamespacedKey(plugin, "coffee"));
        if (accelerator != null) accelerator.shutdown();
        if (dreams != null) dreams.shutdown();
        if (microsleep != null) microsleep.shutdown();
        if (sleep != null) sleep.shutdown();
        if (mobs != null) mobs.shutdown();
        if (hallucinations != null) hallucinations.shutdown();
        if (visibility != null) visibility.clear();
        if (persistence != null && fatigue != null) {
            try { plugin.getServer().getOnlinePlayers().forEach(fatigue::saveHistory); }
            catch (RuntimeException failure) { core.high("Could not save player history: " + failure.getMessage()); }
            try { persistence.saveAll(fatigue.states()); }
            catch (RuntimeException failure) {
                if (core != null) core.high("Final persistence flush failed: " + failure.getClass().getSimpleName());
            }
        }
        if (counts != null) {
            try { counts.flush(); }
            catch (RuntimeException failure) { if (core != null) core.high("Sleep counts not saved: " + failure.getClass().getSimpleName()); }
        }
        plugin.getServer().getServicesManager().unregisterAll(plugin);
        if (core != null) core.mid("Disabled cleanly");
    }
}
