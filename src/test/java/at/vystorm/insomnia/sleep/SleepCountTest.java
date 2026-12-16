package at.vystorm.insomnia.sleep;

import at.vystorm.insomnia.config.InsomniaConfig;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.metadata.FixedMetadataValue;
import org.bukkit.metadata.MetadataValue;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Wave 3 wishes (0.37.0): AFK, vanished and NPC players do not hold up the night; world blacklist matching. */
class SleepCountTest {
    private static Player player(boolean sleeping) {
        Player player = mock(Player.class);
        when(player.getGameMode()).thenReturn(GameMode.SURVIVAL);
        when(player.isSleeping()).thenReturn(sleeping);
        when(player.getMetadata(anyString())).thenReturn(List.of());
        return player;
    }

    @Test void afkAwakePlayersAreNotCountedButAfkSleepersAre() {
        Player sleeper = player(true), awake = player(false), afk = player(false), afkSleeper = player(true);
        Set<Player> away = Set.of(afk, afkSleeper);
        assertEquals(3, SleepAccelerator.countedPlayers(List.of(sleeper, awake, afk, afkSleeper), away::contains));
        assertEquals(4, SleepAccelerator.countedPlayers(List.of(sleeper, awake, afk, afkSleeper), p -> false));
    }

    @Test void npcsVanishedSpectatorsAndIgnoredPlayersAreNotCounted() {
        Plugin plugin = mock(Plugin.class);
        Player npc = player(false);
        when(npc.hasMetadata("NPC")).thenReturn(true);
        Player vanished = player(false);
        when(vanished.getMetadata("vanished")).thenReturn(List.<MetadataValue>of(new FixedMetadataValue(plugin, true)));
        Player shown = player(false);
        when(shown.getMetadata("vanished")).thenReturn(List.<MetadataValue>of(new FixedMetadataValue(plugin, false)));
        Player spectator = player(false);
        when(spectator.getGameMode()).thenReturn(GameMode.SPECTATOR);
        Player ignored = player(false);
        when(ignored.isSleepingIgnored()).thenReturn(true);
        assertEquals(1, SleepAccelerator.countedPlayers(List.of(npc, vanished, shown, spectator, ignored), p -> false));
        assertTrue(SleepAccelerator.hiddenOrNpc(npc));
        assertTrue(SleepAccelerator.hiddenOrNpc(vanished));
        assertFalse(SleepAccelerator.hiddenOrNpc(shown));
    }

    @Test void twoOfThreeSleepWithTheThirdAfkMeansEveryoneSleeps() {
        Player a = player(true), b = player(true), afk = player(false);
        int players = SleepAccelerator.countedPlayers(List.of(a, b, afk), p -> p == afk);
        assertEquals(2, players);
        assertTrue(SleepAccelerator.canAccelerate(2, players, 100, 14000, false));
        assertFalse(SleepAccelerator.canAccelerate(2, 3, 100, 14000, false));
    }

    @Test void disabledWorldNamesMatchWithoutCase() {
        assertTrue(InsomniaConfig.worldListed(List.of("Lobby", " minigames "), "lobby"));
        assertTrue(InsomniaConfig.worldListed(List.of("Lobby", " minigames "), "MINIGAMES"));
        assertFalse(InsomniaConfig.worldListed(List.of("Lobby"), "world"));
        assertFalse(InsomniaConfig.worldListed(List.of(), "world"));
        assertFalse(InsomniaConfig.worldListed(null, "world"));
    }
}
