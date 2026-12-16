package at.vystorm.insomnia.service;

import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SleepNotesTest {
    private static Player player() {
        Player player = mock(Player.class);
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        when(player.isOnline()).thenReturn(true);
        return player;
    }

    @Test void actionBarModeSendsTheLineWithoutPrefixAndNoChat() {
        List<String> bar = new ArrayList<>();
        SleepNotes notes = new SleepNotes(() -> SleepNotes.Mode.ACTION_BAR, (p, text) -> bar.add(text));
        Player player = player();
        notes.send(player, "[Insomnia] Full recovery in 60s.", "Full recovery in 60s.");
        assertEquals(List.of("Full recovery in 60s."), bar);
        verify(player, never()).sendMessage(anyString());
        assertTrue(notes.holding(player.getUniqueId(), System.currentTimeMillis()));
        assertFalse(notes.holding(player.getUniqueId(), System.currentTimeMillis() + SleepNotes.HOLD_MILLIS + 1));
    }

    @Test void chatModeKeepsTheOldChatLine() {
        List<String> bar = new ArrayList<>();
        SleepNotes notes = new SleepNotes(() -> SleepNotes.Mode.CHAT, (p, text) -> bar.add(text));
        Player player = player();
        notes.send(player, "[Insomnia] You are fully rested.", "You are fully rested.");
        verify(player).sendMessage("[Insomnia] You are fully rested.");
        assertTrue(bar.isEmpty());
        assertFalse(notes.holding(player.getUniqueId(), System.currentTimeMillis()));
    }

    @Test void offModeSendsNothing() {
        List<String> bar = new ArrayList<>();
        SleepNotes notes = new SleepNotes(() -> SleepNotes.Mode.OFF, (p, text) -> bar.add(text));
        Player player = player();
        notes.send(player, "a", "b");
        verify(player, never()).sendMessage(anyString());
        assertTrue(bar.isEmpty());
    }

    @Test void brokenActionBarFallsBackToChat() {
        SleepNotes notes = new SleepNotes(() -> SleepNotes.Mode.ACTION_BAR, (p, text) -> { throw new IllegalStateException("old server"); });
        Player player = player();
        notes.send(player, "[Insomnia] x", "x");
        verify(player).sendMessage("[Insomnia] x");
    }

    @Test void actionBarLineWaitsForTheSchedulerSoVanillaCannotReplaceIt() {
        List<String> bar = new ArrayList<>();
        List<Runnable> later = new ArrayList<>();
        SleepNotes notes = new SleepNotes(() -> SleepNotes.Mode.ACTION_BAR, (p, text) -> bar.add(text), later::add);
        Player player = player();
        notes.send(player, "[Insomnia] Full recovery in 60s.", "Full recovery in 60s.");
        assertTrue(bar.isEmpty());
        assertTrue(notes.holding(player.getUniqueId(), System.currentTimeMillis()), "speed line already waits");
        later.forEach(Runnable::run);
        assertEquals(List.of("Full recovery in 60s."), bar);
        Player gone = player();
        when(gone.isOnline()).thenReturn(false);
        notes.send(gone, "a", "b");
        later.get(later.size() - 1).run();
        assertEquals(1, bar.size(), "nothing for a player who left");
        verify(gone, never()).sendMessage(anyString());
    }

    @Test void modeParsingIsForgiving() {
        assertEquals(SleepNotes.Mode.ACTION_BAR, SleepNotes.Mode.parse(null));
        assertEquals(SleepNotes.Mode.ACTION_BAR, SleepNotes.Mode.parse("action-bar"));
        assertEquals(SleepNotes.Mode.CHAT, SleepNotes.Mode.parse(" Chat "));
        assertEquals(SleepNotes.Mode.OFF, SleepNotes.Mode.parse("off"));
        assertEquals(SleepNotes.Mode.OFF, SleepNotes.Mode.parse("false"));
        assertEquals(SleepNotes.Mode.ACTION_BAR, SleepNotes.Mode.parse("whatever"));
    }
}
