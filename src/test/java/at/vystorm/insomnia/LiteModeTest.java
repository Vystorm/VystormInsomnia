package at.vystorm.insomnia;

import at.vystorm.insomnia.testutil.TestServer;
import java.util.List;
import java.util.UUID;
import org.bukkit.GameMode;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginDescriptionFile;
import org.bukkit.plugin.PluginManager;
import org.bukkit.scheduler.BukkitScheduler;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class LiteModeTest {
    @org.junit.jupiter.api.io.TempDir java.nio.file.Path folder;
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void enablesWithMissingOrOldCoreAndStartsOneTimer(boolean oldCore) throws Exception {
        assertThrows(ClassNotFoundException.class, () -> Class.forName("Vystorm.vystorm_core.API"));
        var server = TestServer.fresh();
        var manager = mock(PluginManager.class);
        var scheduler = mock(BukkitScheduler.class);
        when(server.getPluginManager()).thenReturn(manager);
        when(server.getScheduler()).thenReturn(scheduler);
        if (oldCore) {
            Plugin core = mock(Plugin.class);
            when(core.isEnabled()).thenReturn(true);
            when(core.getDescription()).thenReturn(new PluginDescriptionFile("vystorm_core", "0.64.9", "example.Main"));
            when(manager.getPlugin("vystorm_core")).thenReturn(core);
        }
        var plugin = mock(VystormInsomniaPlugin.class, CALLS_REAL_METHODS);
        doReturn(server).when(plugin).getServer();
        doReturn(server.getLogger()).when(plugin).getLogger();
        doReturn(folder.toFile()).when(plugin).getDataFolder();
        Player player = mock(Player.class);
        UUID id = UUID.randomUUID();
        when(server.getOnlinePlayers()).thenAnswer(call -> List.of(player));
        when(player.getUniqueId()).thenReturn(id);
        when(player.getGameMode()).thenReturn(GameMode.SURVIVAL);
        when(player.isSleeping()).thenReturn(true);
        var saved = new YamlConfiguration();
        var file = folder.resolve("lite-fatigue.yml").toFile();
        saved.set(id.toString(), 20.5);
        saved.save(file);
        plugin.onEnable();
        var listener = ArgumentCaptor.forClass(LiteMode.class);
        verify(manager).registerEvents(listener.capture(), same(plugin));
        var join = mock(PlayerJoinEvent.class);
        when(join.getPlayer()).thenReturn(player);
        listener.getValue().join(join);
        verify(player, never()).sendMessage(LiteMode.NOTICE);
        when(player.isOp()).thenReturn(true);
        listener.getValue().join(join);
        verify(player).sendMessage(LiteMode.NOTICE);
        var tick = ArgumentCaptor.forClass(Runnable.class);
        verify(scheduler).runTaskTimer(same(plugin), tick.capture(), eq(20L), eq(20L));
        tick.getValue().run();
        verify(player).sendMessage("You feel rested.");
        listener.getValue().quit(mock(PlayerQuitEvent.class));
        tick.getValue().run();
        plugin.onDisable();
        assertEquals(18.5, YamlConfiguration.loadConfiguration(file).getDouble(id.toString()));
    }

    @Test void metadataVersionGateHandlesRealCoreBuilds() {
        assertTrue(VystormInsomniaPlugin.supportsCore("0.65.0"));
        assertTrue(VystormInsomniaPlugin.supportsCore("0.79.0-Vystorm-Core-26.2"));
        assertFalse(VystormInsomniaPlugin.supportsCore("0.9.9"));
        assertFalse(VystormInsomniaPlugin.supportsCore("unknown"));
    }

    @Test void awakeTimeBuildsFatigueAndBedTimeRepaysIt() {
        assertEquals(0.05, LiteMode.fatigueAfter(0, false, 60), 1e-10);
        assertEquals(100, LiteMode.fatigueAfter(99.99, false, 60));
        assertEquals(14, LiteMode.fatigueAfter(20, true, 6));
        assertEquals(0, LiteMode.fatigueAfter(2, true, 6));
    }
}
