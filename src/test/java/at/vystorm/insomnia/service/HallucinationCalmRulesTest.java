package at.vystorm.insomnia.service;

import at.vystorm.insomnia.InsomniaFlags.Key;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyFloat;
import static org.mockito.ArgumentMatchers.anyInt;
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
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitScheduler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The hallucination check obeys the calm rules: nothing while busy, in combat, after joining or within the budget. */
class HallucinationCalmRulesTest {
    @Test void denialPreventsSoundAndHistory() {
        when(config.denied(Key.HALLUCINATIONS, player)).thenReturn(true);
        assertEquals(HallucinationService.Forced.REFUSED, service.force(player, "door"));
        assertEquals(0, sounds());
        verify(fatigue, never()).markHistory(any(), anyLong(), anyString());
    }

    private InsomniaConfig config;
    private FatigueService fatigue;
    private ActivityService activity;
    private EffectBudget budget;
    private HallucinationService service;
    private Player player;
    private UUID id;

    @BeforeEach void setUp() {
        Server server = TestServer.fresh();
        when(server.getScheduler()).thenReturn(mock(BukkitScheduler.class));
        config = mock(InsomniaConfig.class);
        when(config.volumeFor(org.mockito.ArgumentMatchers.any())).thenReturn(1f);
        when(config.hallucinationsEnabled()).thenReturn(true);
        when(config.hallucinationCheckMillis()).thenReturn(10_000L);
        when(config.hallucinationChance(anyString(), anyDouble())).thenReturn(1.0);
        when(config.hallucinationEffectEnabled(anyString())).thenAnswer(i -> "yawn".equals(i.getArgument(0)) || "door".equals(i.getArgument(0)));
        when(config.hallucinationWeight(anyString(), anyInt())).thenAnswer(i -> i.getArgument(1));
        when(config.cue(anyString())).thenAnswer(i -> SoundCues.DEFAULTS.get(i.getArgument(0)));
        fatigue = mock(FatigueService.class);
        activity = mock(ActivityService.class);
        budget = new EffectBudget();
        player = mock(Player.class);
        id = UUID.randomUUID();
        World world = mock(World.class);
        var pdc = new FakePdc().container;
        when(player.getUniqueId()).thenReturn(id);
        when(player.getWorld()).thenReturn(world);
        when(player.getLocation()).thenReturn(new Location(world, 0, 64, 0));
        when(player.getPersistentDataContainer()).thenReturn(pdc);
        when(server.getOnlinePlayers()).thenAnswer(ignored -> List.of(player));
        when(server.getPlayer(id)).thenReturn(player);
        when(fatigue.stage(id)).thenReturn(InsomniaStage.EXHAUSTED);
        when(fatigue.state(id)).thenReturn(Optional.of(new PlayerFatigueState(id, 0)));
        JavaPlugin plugin = mock(JavaPlugin.class);
        service = new HallucinationService(plugin, config, at.vystorm.insomnia.testutil.TestCore.bridge(), fatigue,
                mock(SleepService.class), new VisibilityLocks(plugin));
        service.connect(activity, budget, null, null, null, null, p -> false, ignored -> false);
    }

    private int sounds() {
        return (int) mockingDetails(player).getInvocations().stream().filter(i -> i.getMethod().getName().equals("playSound")).count();
    }

    @Test void busyCombatAndJoiningKeepItAwayThenOnePerWindowAndNoRepeat() {
        budget.calm(id, 0);
        service.tick(10_000);
        assertEquals(0, sounds(), "two calm minutes after joining");

        budget.busy(id, 200_000);
        service.tick(201_000);
        assertEquals(0, sounds(), "placed a block a second ago");

        budget.container(id, true, 300_000);
        service.tick(400_000);
        assertEquals(0, sounds(), "a chest is open");
        budget.container(id, false, 400_000);

        when(activity.inCombat(id, 500_000)).thenReturn(true);
        service.tick(500_000);
        assertEquals(0, sounds(), "combat");

        service.tick(600_000);
        assertEquals(1, sounds(), "free: one effect");
        verify(fatigue).markHistory(eq(id), eq(600_000L), org.mockito.ArgumentMatchers.startsWith("hallucination:"));
        Effect first = budget.last(id);

        service.tick(610_000);
        service.tick(839_999);
        assertEquals(1, sounds(), "Exhausted: one per four minutes");

        service.tick(850_000); // the next check after 839_999
        assertEquals(2, sounds());
        assertNotEquals(first, budget.last(id), "never the same twice in a row");
    }

    @Test void inTheDreamRealmOrNappingNothingComes() {
        service.connect(activity, budget, null, null, null, null, p -> false, ignored -> true);
        service.tick(600_000);
        verify(player, never()).playSound(any(Location.class), anyString(), any(SoundCategory.class), anyFloat(), anyFloat());
    }

    @Test void adminPreviewShowsAtOnceAndListsEveryEffect() {
        budget.busy(id, 1_000);
        assertEquals(HallucinationService.Forced.DONE, service.force(player, "yawn"));
        assertEquals(1, sounds());
        assertEquals(HallucinationService.Forced.UNKNOWN, service.force(player, "nope"));
        assertEquals(HallucinationService.Forced.REFUSED, service.force(player, "watcher"), "no Watcher service wired in this test");
        assertTrue(service.effects().containsAll(List.of("heavy_eyelids", "whispers", "afterimage", "watcher", "nodding_off", "second_wind")));
    }
}
