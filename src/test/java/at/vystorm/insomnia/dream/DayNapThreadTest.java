package at.vystorm.insomnia.dream;

import Vystorm.vystorm_core.schedule.TaskGroup;
import at.vystorm.insomnia.Threads;
import at.vystorm.insomnia.config.InsomniaConfig;
import java.util.*;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.entity.Pose;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Folia (2026-12, second bot test): a day nap made the once-a-second dream tick check the bed blocks on the global
 * thread, which Folia refuses ("Cannot read world asynchronously" every second). The bed check must run on the
 * napper's own thread.
 */
class DayNapThreadTest {
    @Test void givenFolia_whenTheDreamTickRuns_thenTheNapBedIsReadOnlyOnTheNappersThread() throws Exception {
        DreamService service = mock(DreamService.class, CALLS_REAL_METHODS);
        InsomniaConfig config = mock(InsomniaConfig.class);
        when(config.daytimeBedSleepEnabled()).thenReturn(true);
        World world = mock(World.class);
        Block air = mock(Block.class);
        int[] reads = {0};
        when(world.getBlockAt(anyInt(), anyInt(), anyInt())).thenAnswer(i -> { reads[0]++; return air; });
        when(world.getBlockAt(any(Location.class))).thenAnswer(i -> { reads[0]++; return air; });
        when(air.getRelative(anyInt(), anyInt(), anyInt())).thenReturn(air);
        Player player = mock(Player.class); UUID id = UUID.randomUUID();
        when(player.getUniqueId()).thenReturn(id);
        when(player.getWorld()).thenReturn(world);
        when(player.isSleeping()).thenReturn(true);
        Location bed = new Location(world, 3000.5, 121, 3002.5);
        Class<?> napType = Class.forName(DreamService.class.getName() + "$Nap");
        var constructor = napType.getDeclaredConstructor(Location.class, Location.class, Pose.class, boolean.class, boolean.class);
        constructor.setAccessible(true);
        Map<UUID, Object> naps = new java.util.concurrent.ConcurrentHashMap<>();
        naps.put(id, constructor.newInstance(new Location(world, 3000, 121, 3000), bed, Pose.STANDING, false, false));
        field(service, "naps", naps); field(service, "config", config);
        field(service, "pendingRewards", Collections.synchronizedMap(new LinkedHashMap<>()));
        field(service, "sleep", mock(at.vystorm.insomnia.service.SleepService.class));
        TaskGroup group = mock(TaskGroup.class);
        ArgumentCaptor<Runnable> queued = ArgumentCaptor.forClass(Runnable.class);
        try (var bukkit = mockStatic(Bukkit.class); var groups = mockStatic(TaskGroup.class)) {
            bukkit.when(() -> Bukkit.getPlayer(id)).thenReturn(player);
            groups.when(TaskGroup::regionThreaded).thenReturn(true);
            groups.when(() -> TaskGroup.owns(player)).thenReturn(false);   // the global thread
            Threads.use(group);
            service.tick(1_000);
            org.junit.jupiter.api.Assertions.assertEquals(0, reads[0], "nothing read on the global thread");
            verify(player, never()).wakeup(anyBoolean());
            verify(group).runFor(eq(player), queued.capture());
            queued.getValue().run();                                            // his thread
            org.junit.jupiter.api.Assertions.assertTrue(reads[0] > 0, "the bed is read on his thread");
            verify(player).wakeup(false);                                       // air is no bed: the nap ends there
            org.junit.jupiter.api.Assertions.assertTrue(naps.isEmpty());
        } finally {
            Threads.use(null);
        }
    }

    private static void field(Object target, String name, Object value) throws Exception {
        var field = DreamService.class.getDeclaredField(name); field.setAccessible(true); field.set(target, value);
    }
}
