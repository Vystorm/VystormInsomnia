package at.vystorm.insomnia.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import at.vystorm.insomnia.api.InsomniaStage;
import at.vystorm.insomnia.config.InsomniaConfig;
import at.vystorm.insomnia.model.PlayerFatigueState;
import at.vystorm.insomnia.testutil.FakePdc;
import at.vystorm.insomnia.testutil.TestServer;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.bukkit.GameMode;
import org.bukkit.Server;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.junit.jupiter.api.Test;

/** Second wind: once per awake cycle at 60+, three minutes, then +5 fatigue. */
class SecondWindServiceTest {
    private static final List<Double> STAGES = List.of(20.0, 40.0, 60.0, 80.0);

    @Test void previewPreservesBoostAndCost() {
        var config = mock(InsomniaConfig.class);
        Player player = mock(Player.class);
        var pdc = new FakePdc().container;
        when(player.getPersistentDataContainer()).thenReturn(pdc);
        AwakeCycle.markSecondWind(pdc, 42L);
        var service = new SecondWindService(config, mock(FatigueService.class), id -> false);
        service.potions = p -> fail("preview applied potions");
        service.preview(player, 1000L);
        assertEquals(42L, AwakeCycle.secondWindDue(pdc));
    }

    @Test void dueTable() {
        record Row(boolean enabled, boolean used, double fatigue, boolean eligible, boolean due) {}
        for (Row row : List.of(
                new Row(true, false, 60.0, true, true),
                new Row(true, false, 59.9, true, false),
                new Row(true, false, 95.0, true, true),
                new Row(true, true, 70.0, true, false),
                new Row(false, false, 70.0, true, false),
                new Row(true, false, 70.0, false, false))) {
            assertEquals(row.due(), SecondWindService.due(row.enabled(), row.used(), row.fatigue(), STAGES, row.eligible()), row.toString());
        }
    }

    @Test void oncePerAwakeCycleThenTheCostThenANewCycleAfterRest() {
        Server server = TestServer.fresh();
        InsomniaConfig config = mock(InsomniaConfig.class);
        when(config.stageThresholds()).thenReturn(STAGES);
        when(config.secondWindEnabled()).thenReturn(true);
        when(config.message(any(), anyString(), any(Object[].class))).thenAnswer(i -> i.getArgument(1));
        FatigueService fatigue = mock(FatigueService.class);
        Player player = mock(Player.class);
        UUID id = UUID.randomUUID();
        FakePdc pdc = new FakePdc();
        when(player.getUniqueId()).thenReturn(id);
        when(player.getPersistentDataContainer()).thenReturn(pdc.container);
        when(player.getGameMode()).thenReturn(GameMode.SURVIVAL);
        when(server.getOnlinePlayers()).thenAnswer(ignored -> List.of(player));
        when(fatigue.ready(id)).thenReturn(true);
        when(fatigue.state(id)).thenReturn(Optional.of(new PlayerFatigueState(id, 0)));
        when(fatigue.stage(id)).thenReturn(InsomniaStage.OVERMUEDET);
        double[] value = {55.0};
        when(fatigue.fatigue(id)).thenAnswer(i -> value[0]);
        SecondWindService service = new SecondWindService(config, fatigue, ignored -> false);
        int[] boosts = {0};
        service.potions = p -> boosts[0]++;

        service.tick(1_000);
        assertEquals(0, boosts[0]);
        value[0] = 62.0;
        service.tick(2_000);
        assertEquals(1, boosts[0]);
        verify(player).sendMessage("second_wind.start");
        verify(fatigue).markHistory(eq(id), eq(2_000L), org.mockito.ArgumentMatchers.startsWith("hallucination:second_wind:"));
        service.tick(3_000);
        service.tick(2_000 + SecondWindService.DURATION_MILLIS - 1);
        verify(fatigue, never()).addFatigue(any(), anyDouble());
        service.tick(2_000 + SecondWindService.DURATION_MILLIS);
        verify(fatigue).addFatigue(id, SecondWindService.COST);
        verify(player).sendMessage("second_wind.end");
        value[0] = 75.0;
        service.tick(2_000 + SecondWindService.DURATION_MILLIS + 60_000);
        assertEquals(1, boosts[0], "still once in this awake cycle");

        value[0] = 5.0; // slept
        service.tick(10_000_000);
        value[0] = 61.0;
        service.tick(10_001_000);
        assertEquals(2, boosts[0], "a new cycle, a new Second wind");
    }

    @Test void nothingForSleepersDreamersAndCreative() {
        Server server = TestServer.fresh();
        InsomniaConfig config = mock(InsomniaConfig.class);
        when(config.stageThresholds()).thenReturn(STAGES);
        when(config.secondWindEnabled()).thenReturn(true);
        FatigueService fatigue = mock(FatigueService.class);
        Player player = mock(Player.class);
        UUID id = UUID.randomUUID();
        when(player.getUniqueId()).thenReturn(id);
        var playerPdc = new FakePdc().container;
        when(player.getPersistentDataContainer()).thenReturn(playerPdc);
        when(server.getOnlinePlayers()).thenAnswer(ignored -> List.of(player));
        when(fatigue.ready(id)).thenReturn(true);
        when(fatigue.state(id)).thenReturn(Optional.of(new PlayerFatigueState(id, 0)));
        when(fatigue.fatigue(id)).thenReturn(70.0);
        int[] boosts = {0};
        when(player.getGameMode()).thenReturn(GameMode.CREATIVE);
        var creative = new SecondWindService(config, fatigue, ignored -> false);
        creative.potions = p -> boosts[0]++;
        creative.tick(1_000);
        when(player.getGameMode()).thenReturn(GameMode.SURVIVAL);
        var dreaming = new SecondWindService(config, fatigue, ignored -> true); // in the Dream Realm
        dreaming.potions = p -> boosts[0]++;
        dreaming.tick(1_000);
        when(player.isSleeping()).thenReturn(true);
        var sleeping = new SecondWindService(config, fatigue, ignored -> false);
        sleeping.potions = p -> boosts[0]++;
        sleeping.tick(1_000);
        assertEquals(0, boosts[0]);
    }
}
