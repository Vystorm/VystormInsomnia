package at.vystorm.insomnia.service;

import at.vystorm.insomnia.api.SleepStage;
import at.vystorm.insomnia.config.InsomniaConfig;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SleepServiceTest {
    @Test void dreamUsesBedQualityAndElapsedTimeWithoutFullRestReset() {
        var config = at.vystorm.insomnia.SwitchDefaults.on(mock(InsomniaConfig.class));
        when(config.sleepRecoveryPerSecond()).thenReturn(.1);
        when(config.debtRecoveryPerSecond()).thenReturn(.05);
        when(config.fallingAsleepMillis()).thenReturn(10_000L);
        when(config.lightSleepMillis()).thenReturn(20_000L);
        when(config.deepSleepMillis()).thenReturn(30_000L);
        var fatigue = mock(FatigueService.class);
        var persistence = mock(PersistenceService.class);
        var quality = mock(SleepQualityService.class);
        var rested = mock(RestedBonusService.class);
        var stimulants = mock(StimulantService.class);
        var mobs = mock(InsomniaMobService.class);
        var player = mock(org.bukkit.entity.Player.class);
        var id = java.util.UUID.randomUUID();
        var state = new at.vystorm.insomnia.model.PlayerFatigueState(id, 1000);
        state.fatigue(80); state.sleepDebt(40);
        when(player.getUniqueId()).thenReturn(id); when(player.isOnline()).thenReturn(true);
        when(fatigue.ready(id)).thenReturn(true); when(fatigue.require(id)).thenReturn(state);
        var manager = mock(org.bukkit.plugin.PluginManager.class);
        try (var bukkit = org.mockito.Mockito.mockStatic(org.bukkit.Bukkit.class)) {
            bukkit.when(() -> org.bukkit.Bukkit.getPlayer(id)).thenReturn(player);
            bukkit.when(org.bukkit.Bukkit::getPluginManager).thenReturn(manager);
            var sleep = new SleepService(config, fatigue, persistence, quality, rested, stimulants, mobs);
            org.junit.jupiter.api.Assertions.assertTrue(sleep.startDream(player, 1000, .5));
            sleep.tick(61_000);
            assertEquals(77, state.fatigue(), .0001);
            assertEquals(38.5, state.sleepDebt(), .0001);
            org.mockito.Mockito.verifyNoInteractions(quality, rested, stimulants);
            org.junit.jupiter.api.Assertions.assertTrue(sleep.isDreamSleeping(id));
        }
    }

    @Test
    void sleepPhaseBoundariesReachRestedOnlyAfterFullDeepSleepDuration() throws Exception {
        InsomniaConfig config = at.vystorm.insomnia.SwitchDefaults.on(mock(InsomniaConfig.class));
        when(config.fallingAsleepMillis()).thenReturn(10_000L);
        when(config.lightSleepMillis()).thenReturn(20_000L);
        when(config.deepSleepMillis()).thenReturn(30_000L);
        SleepService service = new SleepService(config, null, null, null, null, null, null);
        Method stageAt = SleepService.class.getDeclaredMethod("stageAt", long.class);
        stageAt.setAccessible(true);

        assertEquals(SleepStage.FALLING_ASLEEP, stageAt(stageAt, service, 9_999L));
        assertEquals(SleepStage.LIGHT_SLEEP, stageAt(stageAt, service, 10_000L));
        assertEquals(SleepStage.DEEP_SLEEP, stageAt(stageAt, service, 30_000L));
        assertEquals(SleepStage.RESTED, stageAt(stageAt, service, 60_000L));
    }

    private static SleepStage stageAt(Method method, SleepService service, long elapsed) throws Exception {
        return (SleepStage) method.invoke(service, elapsed);
    }

    /**
     * Folia (2026-12, bot test): the sleep tick runs on the global thread and read the blocks around every sleeper
     * there (sleep quality), which threw, so fatigue barely dropped. Each sleeper's second must run on his thread.
     */
    @Test void givenFolia_whenTheSleepTickRuns_thenEachSleepersWorkRunsOnHisThread() {
        var config = at.vystorm.insomnia.SwitchDefaults.on(mock(InsomniaConfig.class));
        when(config.sleepRecoveryPerSecond()).thenReturn(.1);
        when(config.debtRecoveryPerSecond()).thenReturn(.05);
        when(config.fallingAsleepMillis()).thenReturn(10_000L);
        when(config.lightSleepMillis()).thenReturn(20_000L);
        when(config.deepSleepMillis()).thenReturn(30_000L);
        when(config.qualityRecheckMillis()).thenReturn(1_000L);
        when(config.sleepEnabled()).thenReturn(true);
        var fatigue = mock(FatigueService.class);
        var quality = mock(SleepQualityService.class);
        when(quality.calculate(org.mockito.ArgumentMatchers.any())).thenReturn(1.0);
        var player = mock(org.bukkit.entity.Player.class);
        var id = java.util.UUID.randomUUID();
        var state = new at.vystorm.insomnia.model.PlayerFatigueState(id, 1000);
        state.fatigue(80); state.sleepDebt(40);
        when(player.getUniqueId()).thenReturn(id); when(player.isOnline()).thenReturn(true); when(player.isSleeping()).thenReturn(true);
        when(fatigue.ready(id)).thenReturn(true); when(fatigue.require(id)).thenReturn(state);
        var group = mock(Vystorm.vystorm_core.schedule.TaskGroup.class);
        var queued = org.mockito.ArgumentCaptor.forClass(Runnable.class);
        try (var bukkit = org.mockito.Mockito.mockStatic(org.bukkit.Bukkit.class);
             var groups = org.mockito.Mockito.mockStatic(Vystorm.vystorm_core.schedule.TaskGroup.class)) {
            bukkit.when(() -> org.bukkit.Bukkit.getPlayer(id)).thenReturn(player);
            bukkit.when(org.bukkit.Bukkit::getPluginManager).thenReturn(mock(org.bukkit.plugin.PluginManager.class));
            groups.when(Vystorm.vystorm_core.schedule.TaskGroup::regionThreaded).thenReturn(true);
            groups.when(() -> Vystorm.vystorm_core.schedule.TaskGroup.owns(player)).thenReturn(false);   // the global thread
            at.vystorm.insomnia.Threads.use(group);
            var sleep = new SleepService(config, fatigue, mock(PersistenceService.class), quality, mock(RestedBonusService.class),
                    mock(StimulantService.class), mock(InsomniaMobService.class));
            sleep.start(player, 1000);
            org.mockito.Mockito.verify(quality, org.mockito.Mockito.times(1)).calculate(player);   // bed enter: his own thread
            sleep.tick(11_000);
            org.mockito.Mockito.verify(quality, org.mockito.Mockito.times(1)).calculate(player);   // nothing read on the global thread
            assertEquals(80, state.fatigue(), .0001);
            org.mockito.Mockito.verify(group).runFor(org.mockito.ArgumentMatchers.eq(player), queued.capture());
            queued.getValue().run();                                                             // his thread
            org.mockito.Mockito.verify(quality, org.mockito.Mockito.times(2)).calculate(player);
            assertEquals(79, state.fatigue(), .0001);
        } finally {
            at.vystorm.insomnia.Threads.use(null);
        }
    }
}
