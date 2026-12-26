package at.vystorm.insomnia.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import at.vystorm.insomnia.config.InsomniaConfig;
import at.vystorm.insomnia.core.CoreBridge;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Zombie;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;

/** Cleanup after a crash removes only Watchers: a builder's armor stand and its items are never touched. */
class WatcherOrphansTest {
    private final CoreBridge core = mock(CoreBridge.class, RETURNS_DEEP_STUBS);
    private final WatcherService watchers = new WatcherService(mock(Plugin.class), core, mock(InsomniaConfig.class));

    private ArmorStand stand(Set<String> tags, String nbt) {
        ArmorStand stand = mock(ArmorStand.class);
        when(stand.getUniqueId()).thenReturn(UUID.randomUUID());
        when(stand.getScoreboardTags()).thenReturn(tags);
        when(core.getNbt(stand, WatcherService.TAG)).thenReturn(nbt);
        return stand;
    }

    @Test void startCleanupRemovesTaggedWatchersAndKeepsOtherArmorStands() {
        ArmorStand display = stand(Set.of("shop_display"), null);
        ArmorStand byTag = stand(Set.of(WatcherService.SCOREBOARD_TAG), null);
        ArmorStand byNbt = stand(Set.of(), UUID.randomUUID().toString());
        World world = mock(World.class);
        when(world.getEntitiesByClass(ArmorStand.class)).thenReturn(List.of(display, byTag, byNbt));
        try (var bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(Bukkit::getWorlds).thenReturn(List.of(world));
            watchers.cleanupOrphans();
        }
        verify(byTag).remove();
        verify(byNbt).remove();
        verify(display, never()).remove();
    }

    @Test void onlyArmorStandsCanBeWatchers() {
        Zombie zombie = mock(Zombie.class);
        when(zombie.getScoreboardTags()).thenReturn(Set.of(WatcherService.SCOREBOARD_TAG));
        assertFalse(watchers.isOrphan(zombie));
    }

    @Test void deathOfAnOrdinaryArmorStandKeepsItsDrops() {
        ArmorStand display = stand(Set.of(), null);
        List<ItemStack> drops = new ArrayList<>(List.of(mock(ItemStack.class)));
        EntityDeathEvent event = mock(EntityDeathEvent.class);
        when(event.getEntity()).thenReturn(display);
        when(event.getDrops()).thenReturn(drops);
        assertFalse(watchers.handleDeath(event));
        assertEquals(1, drops.size());
        verify(event, never()).setDroppedExp(0);

        ArmorStand leftover = stand(Set.of(WatcherService.SCOREBOARD_TAG), null);
        when(event.getEntity()).thenReturn(leftover);
        assertTrue(watchers.handleDeath(event));
        assertTrue(drops.isEmpty(), "a Watcher never drops anything");
        verify(event).setDroppedExp(0);
    }
}
