package at.vystorm.insomnia.service;

import at.vystorm.insomnia.InsomniaFlags.Key;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyFloat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

import at.vystorm.insomnia.api.InsomniaStage;
import at.vystorm.insomnia.config.InsomniaConfig;
import at.vystorm.insomnia.core.CoreBridge;
import at.vystorm.insomnia.model.PlayerFatigueState;
import at.vystorm.insomnia.testutil.FakePdc;
import at.vystorm.insomnia.testutil.TestServer;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Nodding off (0.33.0): a warning first; moving shakes it off, staying idle ends in the blink or the microsleep. */
class NoddingOffTest {
    @Test void deniedMicrosleepStartsNoWarning() {
        when(config.denied(Key.MICROSLEEP, player)).thenReturn(true);
        assertFalse(service.warn(player, 1000L, false));
        assertFalse(service.warning(id));
    }

    private Server server;
    private InsomniaConfig config;
    private FatigueService fatigue;
    private SleepService sleep;
    private ActivityService activity;
    private EffectBudget budget;
    private MicrosleepService service;
    private Player player;
    private UUID id;
    private PlayerFatigueState state;
    private long lastInput = 500L;

    @BeforeEach void setUp() {
        server = TestServer.fresh();
        config = mock(InsomniaConfig.class);
        when(config.volumeFor(org.mockito.ArgumentMatchers.any())).thenReturn(1f);
        when(config.cue(anyString())).thenAnswer(i -> SoundCues.DEFAULTS.get(i.getArgument(0)));
        when(config.message(any(), anyString())).thenAnswer(i -> i.getArgument(1));
        when(config.microsleepMinSeconds()).thenReturn(1);
        when(config.microsleepMaxSeconds()).thenReturn(2);
        CoreBridge core = mock(CoreBridge.class);
        when(core.api()).thenReturn(at.vystorm.insomnia.testutil.TestCore.api());
        fatigue = mock(FatigueService.class);
        sleep = mock(SleepService.class);
        activity = mock(ActivityService.class);
        budget = new EffectBudget();
        id = UUID.randomUUID();
        when(activity.lastInputAt(id)).thenAnswer(i -> lastInput);
        player = mock(Player.class);
        World world = mock(World.class);
        when(player.getUniqueId()).thenReturn(id);
        when(player.isOnline()).thenReturn(true);
        when(player.getWorld()).thenReturn(world);
        when(player.getLocation()).thenReturn(new Location(world, 0, 64, 0));
        when(player.getGameMode()).thenReturn(GameMode.SURVIVAL);
        var playerPdc = new FakePdc().container;
        when(player.getPersistentDataContainer()).thenReturn(playerPdc);
        when(server.getPlayer(id)).thenReturn(player);
        when(server.getOnlinePlayers()).thenAnswer(ignored -> List.of(player));
        state = new PlayerFatigueState(id, 0L);
        when(fatigue.ready(id)).thenReturn(true);
        when(fatigue.require(id)).thenReturn(state);
        when(fatigue.state(id)).thenReturn(Optional.of(state));
        when(fatigue.stage(id)).thenReturn(InsomniaStage.SLEEP_DEPRIVATION);
        service = spy(new MicrosleepService(mock(JavaPlugin.class), config, core, fatigue, sleep, activity,
                new VisibilityLocks(mock(JavaPlugin.class)), (task, ticks) -> { }));
        service.connect(budget, p -> false);
        service.blink = p -> blinks++;
    }

    private int blinks;

    @Test void stepTable() {
        var warning = new MicrosleepService.Warning(1_000, 6_000, false, 500);
        record Row(long now, long input, boolean busy, MicrosleepService.WarningStep step) {}
        for (Row row : List.of(
                new Row(2_000, 500, false, MicrosleepService.WarningStep.WAIT),
                new Row(5_999, 500, false, MicrosleepService.WarningStep.WAIT),
                new Row(6_000, 500, false, MicrosleepService.WarningStep.DUE),
                new Row(3_000, 2_500, false, MicrosleepService.WarningStep.AVERTED),
                new Row(9_000, 8_000, false, MicrosleepService.WarningStep.AVERTED),
                new Row(3_000, 500, true, MicrosleepService.WarningStep.AVERTED))) {
            assertEquals(row.step(), MicrosleepService.step(warning, row.now(), row.input(), row.busy()), row.toString());
        }
    }

    @Test void movingDuringTheWarningShakesItOff() {
        assertTrue(service.warn(player, 1_000, false));
        verify(player).playSound(any(Location.class), anyString(), any(SoundCategory.class), anyFloat(), anyFloat());
        assertFalse(service.warn(player, 1_500, false), "one warning at a time");
        lastInput = 3_000; // the player moved
        service.tick(4_000);
        assertFalse(service.warning(id));
        verify(service, never()).start(any(), org.mockito.ArgumentMatchers.anyLong());
        verify(fatigue).markHistory(org.mockito.ArgumentMatchers.eq(id), org.mockito.ArgumentMatchers.eq(4_000L),
                org.mockito.ArgumentMatchers.startsWith("hallucination:nodding_off_averted:"));
    }

    @Test void stayingIdleEndsInTheMicrosleep() {
        doReturn(true).when(service).start(player, 6_000);
        service.warn(player, 1_000, false);
        service.tick(5_999);
        assertTrue(service.warning(id), "still waiting");
        service.tick(6_000);
        assertFalse(service.warning(id));
        verify(service).start(player, 6_000);
    }

    @Test void atOvertiredOnlyABlinkAndNothingForCalmVisuals() {
        service.warn(player, 1_000, true);
        service.tick(6_000);
        verify(service, never()).start(any(), org.mockito.ArgumentMatchers.anyLong());
        assertEquals(1, blinks);
        service.connect(budget, p -> true);
        service.warn(player, 10_000, true);
        service.tick(15_000);
        verify(service, never()).start(any(), org.mockito.ArgumentMatchers.anyLong());
        assertEquals(1, blinks, "calm visuals: the warning text stays, the blink does not come");
    }

    @Test void neverStartsWhileBusyOrInCombatAndNeverForTheUnannouncedSwitchOff() {
        when(config.microsleepEnabled()).thenReturn(true);
        when(config.microsleepMinFatigue()).thenReturn(80.0);
        when(config.microsleepChance()).thenReturn(1.0);
        when(config.microsleepCheckMillis()).thenReturn(10_000L);
        when(config.hallucinationEffectEnabled("nodding_off")).thenReturn(true);
        state.addFatigue(90.0);
        state.insomniaStage(InsomniaStage.SLEEP_DEPRIVATION);
        budget.busy(id, 9_000); // placed a block a second ago
        service.tick(10_000);
        assertFalse(service.warning(id), "busy");
        when(activity.inCombat(id, 30_000)).thenReturn(true);
        service.tick(30_000);
        assertFalse(service.warning(id), "combat");
        service.tick(50_000);
        assertTrue(service.warning(id), "idle and calm: the warning comes, not the microsleep");
        verify(service, never()).start(any(), org.mockito.ArgumentMatchers.anyLong());
        assertEquals(Effect.NODDING_OFF, budget.last(id), "it spends the shared budget");
    }

    @Test void theOldMicrosleepOnlyWithTheSwitch() {
        when(config.microsleepEnabled()).thenReturn(true);
        when(config.microsleepMinFatigue()).thenReturn(80.0);
        when(config.microsleepChance()).thenReturn(1.0);
        when(config.microsleepUnannounced()).thenReturn(true);
        state.addFatigue(90.0);
        state.insomniaStage(InsomniaStage.SLEEP_DEPRIVATION);
        doReturn(false).when(service).start(any(), org.mockito.ArgumentMatchers.anyLong());
        service.tick(10_000);
        verify(service).start(player, 10_000);
        assertFalse(service.warning(id));
    }
}
