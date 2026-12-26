package at.vystorm.insomnia.command;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import Vystorm.vystorm_core.lang.Lang;
import at.vystorm.insomnia.ui.Messages;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.bukkit.command.Command;
import org.bukkit.command.ConsoleCommandSender;
import org.junit.jupiter.api.Test;

/** /dream, /wake and /dreamloot from the console answer from the language files, not with hard-coded English. */
class DreamCommandTest {
    private static String read(String name) throws Exception {
        try (InputStream in = DreamCommandTest.class.getResourceAsStream("/lang/" + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test void consoleGetsThePlayerOnlyTextOfTheLanguageFiles() throws Exception {
        Messages messages = new Messages(Lang.create("VystormInsomnia", Map.of("en", read("en.yml"))));
        DreamCommand dream = new DreamCommand(null, messages);
        ConsoleCommandSender console = mock(ConsoleCommandSender.class);
        Command command = mock(Command.class);
        when(command.getName()).thenReturn("dream");
        assertTrue(dream.onCommand(console, command, "dream", new String[0]));
        verify(console).sendMessage(messages.chat(console, "player_only"));
        verify(console, never()).sendMessage("Only players can use this command.");
    }
}
