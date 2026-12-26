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

    @Test void worldPatternsUseStarAndQuestionMark() {
        assertTrue(InsomniaConfig.worldListed(List.of("dungeon_*"), "Dungeon_4711"));
        assertTrue(InsomniaConfig.worldListed(List.of("*_temp"), "arena_temp"));
        assertTrue(InsomniaConfig.worldListed(List.of("run?"), "run7"));
        assertTrue(InsomniaConfig.worldListed(List.of("*"), "anything"));
        assertFalse(InsomniaConfig.worldListed(List.of("dungeon_*"), "world"));
        assertFalse(InsomniaConfig.worldListed(List.of("run?"), "run12"));
        assertFalse(InsomniaConfig.worldListed(List.of("   "), "world"));
    }

    @Test void whitelistLimitsWorldsAndBlacklistWins() {
        List<String> none = List.of();
        // no lists: on everywhere
        assertFalse(InsomniaConfig.worldOff(none, none, "world", "InsomniaDream"));
        // blacklist only
        assertTrue(InsomniaConfig.worldOff(none, List.of("lobby"), "Lobby", "InsomniaDream"));
        assertFalse(InsomniaConfig.worldOff(none, List.of("lobby"), "world", "InsomniaDream"));
        // whitelist only: listed worlds on, every other world (temporary worlds of other plugins) off
        List<String> survival = List.of("world", "world_nether");
        assertFalse(InsomniaConfig.worldOff(survival, none, "world_nether", "InsomniaDream"));
        assertTrue(InsomniaConfig.worldOff(survival, none, "bw_arena_12", "InsomniaDream"));
        // the own Dream Realm is never shut out by the whitelist, but the blacklist still counts
        assertFalse(InsomniaConfig.worldOff(survival, none, "insomniadream", "InsomniaDream"));
        assertTrue(InsomniaConfig.worldOff(survival, List.of("InsomniaDream"), "InsomniaDream", "InsomniaDream"));
        // on both lists: disabled
        assertTrue(InsomniaConfig.worldOff(List.of("survival_*"), List.of("survival_old"), "survival_old", "InsomniaDream"));
        assertFalse(InsomniaConfig.worldOff(List.of("survival_*"), List.of("survival_old"), "survival_new", "InsomniaDream"));
        // a whitelist of blank entries is treated as empty
        assertFalse(InsomniaConfig.worldOff(List.of(""), none, "world", "InsomniaDream"));
    }
}
