package at.vystorm.insomnia.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import Vystorm.vystorm_core.storage.VersionedStore;
import at.vystorm.insomnia.config.InsomniaConfig;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

/** Nights slept and dreams for the rankings sleep:nights and sleep:dreams (0.32.0). */
class SleepCountsTest {
    /** In-memory stand-in for the Core file behind {@link VersionedStore}. */
    static final class Memory implements VersionedStore.Backend {
        String raw; int writes; boolean fail;
        public String read() { return raw; }
        public void write(String s) { if (fail) throw new IllegalStateException("disk full"); raw = s; writes++; }
        SleepCounts open(AtomicBoolean on) {
            return new SleepCounts(new VersionedStore<>(this, SleepCounts.Data.class, 1, Map.of(), SleepCounts.Data::new, null), on::get);
        }
    }

    private static final UUID ALEX = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID SAM = UUID.fromString("00000000-0000-0000-0000-00000000000b");

    @Test void givenCounts_whenFlushedAndReopened_thenOrderValuesAndNamesSurviveARestart() {
        Memory disk = new Memory();
        SleepCounts counts = disk.open(new AtomicBoolean(true));
        int opened = disk.writes;   // Core writes a new, empty file when it opens one
        counts.night(ALEX, "Alex"); counts.night(ALEX, "Alex"); counts.night(SAM, "Sam");
        counts.dream(SAM, "Sam"); counts.dream(SAM, "Samuel");
        assertEquals(opened, disk.writes, "a count alone writes nothing");
        counts.flush();
        counts.flush();
        assertEquals(opened + 1, disk.writes, "one write for all changes, none when nothing changed");
        SleepCounts again = disk.open(new AtomicBoolean(true));
        assertEquals(List.of(ALEX, SAM), again.topNights(10).stream().map(SleepCounts.Row::player).toList());
        assertEquals(List.of(2L, 1L), again.topNights(10).stream().map(SleepCounts.Row::value).toList());
        assertEquals(List.of(new SleepCounts.Row(SAM, "Samuel", 2)), again.topDreams(10), "Alex never dreamed and is not listed");
        assertEquals(1, again.topNights(1).size());
    }

    @Test void givenTheSwitchOff_whenCounted_thenNothingChanges() {
        Memory disk = new Memory();
        AtomicBoolean on = new AtomicBoolean(false);
        SleepCounts counts = disk.open(on);
        int opened = disk.writes;
        counts.night(ALEX, "Alex");
        counts.dream(ALEX, "Alex");
        counts.flush();
        assertEquals(0, counts.nights(ALEX));
        assertEquals(opened, disk.writes);
        on.set(true);
        counts.night(ALEX, "Alex");
        assertEquals(1, counts.nights(ALEX));
    }

    @Test void givenAFailedWrite_whenFlushedAgain_thenTheChangesAreWrittenThen() {
        Memory disk = new Memory();
        SleepCounts counts = disk.open(new AtomicBoolean(true));
        counts.night(ALEX, "Alex");
        disk.fail = true;
        assertThrows(IllegalStateException.class, counts::flush);
        disk.fail = false;
        counts.flush();
        assertEquals(1, disk.open(new AtomicBoolean(true)).nights(ALEX));
    }

    @Test void givenABedSleepUntilRestedAndADream_whenTicked_thenOneNightAndOneDreamAreCounted() {
        var config = at.vystorm.insomnia.SwitchDefaults.on(mock(InsomniaConfig.class));
        when(config.fallingAsleepMillis()).thenReturn(10_000L);
        when(config.lightSleepMillis()).thenReturn(20_000L);
        when(config.deepSleepMillis()).thenReturn(30_000L);
        when(config.cozyEnabled()).thenReturn(false);
        var fatigue = mock(FatigueService.class);
        var player = mock(org.bukkit.entity.Player.class);
        var dreamer = mock(org.bukkit.entity.Player.class);
        var pdc = new at.vystorm.insomnia.testutil.FakePdc().container;
        when(player.getPersistentDataContainer()).thenReturn(pdc);
        AwakeCycle.markSecondWind(pdc, 80_000L);
        when(player.getUniqueId()).thenReturn(ALEX); when(player.getName()).thenReturn("Alex");
        when(player.isOnline()).thenReturn(true); when(player.isSleeping()).thenReturn(true);
        when(dreamer.getUniqueId()).thenReturn(SAM); when(dreamer.getName()).thenReturn("Sam"); when(dreamer.isOnline()).thenReturn(true);
        for (UUID id : List.of(ALEX, SAM)) {
            when(fatigue.ready(id)).thenReturn(true);
            when(fatigue.require(id)).thenReturn(new at.vystorm.insomnia.model.PlayerFatigueState(id, 1000));
        }
        Memory disk = new Memory();
        SleepCounts counts = disk.open(new AtomicBoolean(true));
        var manager = mock(org.bukkit.plugin.PluginManager.class);
        try (var bukkit = org.mockito.Mockito.mockStatic(org.bukkit.Bukkit.class)) {
            bukkit.when(() -> org.bukkit.Bukkit.getPlayer(ALEX)).thenReturn(player);
            bukkit.when(() -> org.bukkit.Bukkit.getPlayer(SAM)).thenReturn(dreamer);
            bukkit.when(org.bukkit.Bukkit::getPluginManager).thenReturn(manager);
            var sleep = new SleepService(config, fatigue, mock(PersistenceService.class), mock(SleepQualityService.class),
                    mock(RestedBonusService.class), mock(StimulantService.class), mock(InsomniaMobService.class));
            sleep.counts(counts);
            fatigue.require(ALEX).fatigue(40);
            sleep.start(player, 1000);
            assertEquals(40, sleep.admissionFatigue(ALEX, 39));
            sleep.wakeWhenRested(player);
            assertTrue(sleep.startDream(dreamer, 1000, .5));
            sleep.tick(30_000);
            assertEquals(0, counts.nights(ALEX), "not rested yet");
            sleep.tick(61_000);
            sleep.tick(62_000);
        }
        org.mockito.Mockito.verify(player).wakeup(false);
        assertEquals(-1L, AwakeCycle.secondWindDue(pdc));
        assertEquals(1, counts.nights(ALEX));
        assertEquals(0, counts.dreams(ALEX));
        assertEquals(1, counts.dreams(SAM));
        assertEquals(0, counts.nights(SAM), "a dream visit that reaches rested is no night in bed");
    }
}
