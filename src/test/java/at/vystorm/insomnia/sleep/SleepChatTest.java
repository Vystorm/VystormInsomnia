package at.vystorm.insomnia.sleep;

import Vystorm.vystorm_core.API;
import Vystorm.vystorm_core.lang.Lang;
import at.vystorm.insomnia.config.InsomniaConfig;
import at.vystorm.insomnia.service.FatigueService;
import at.vystorm.insomnia.ui.Messages;
import net.kyori.adventure.text.Component;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SleepChatTest {
    @Test void selectingRememberThenCustomHourUsesTheSameChoiceHandler() throws Exception {
        API api = mock(API.class, RETURNS_DEEP_STUBS);
        var config = mock(InsomniaConfig.class);
        when(config.sleepDialogEnabled()).thenReturn(true);
        when(config.sleepDialogCustomTime()).thenReturn(true);
        var accelerator = mock(SleepAccelerator.class);
        Plugin plugin = mock(Plugin.class);
        when(plugin.getName()).thenReturn("Insomnia");
        Player player = mock(Player.class);
        when(player.locale()).thenReturn(Locale.US);
        when(player.isSleeping()).thenReturn(true);
        World world = mock(World.class);
        when(player.getWorld()).thenReturn(world);
        when(accelerator.active(world)).thenReturn(true);
        Messages texts;
        try (var file = getClass().getResourceAsStream("/lang/en.yml")) {
            texts = new Messages(Lang.create("Insomnia", Map.of("en", new String(file.readAllBytes(), StandardCharsets.UTF_8))));
        }
        var dialog = spy(new SleepDialog(plugin, api, config, texts, accelerator, null, mock(FatigueService.class)));
        var prefs = mock(SleepPreferences.class);
        doReturn(prefs).when(dialog).prefs(player);
        when(prefs.mode()).thenReturn(SleepPreferences.Mode.CHAT);
        when(prefs.choice()).thenReturn(new SleepPreferences.Choice("morning", 7));
        Map<String, Consumer<Player>> actions = new HashMap<>();
        var chat = mock(Vystorm.vystorm_core._uiMethods.chat.ChatActionsInterface.class);
        when(api.message().chat()).thenReturn(chat);
        doReturn(Component.text("")).when(chat).text(anyString());
        when(chat.settings(anyString(), anyString())).thenReturn(Component.empty());
        when(chat.button(anyString(), anyString(), any())).thenAnswer(call -> {
            String label = call.getArgument(0);
            actions.put(label, call.getArgument(2));
            return Component.text(label);
        });
        dialog.night(player);
        actions.get("[ ] " + texts.plain(player, "sleep_choice.remember")).accept(player);
        actions.get(texts.text(player, "sleep_choice.button.custom")).accept(player);
        assertEquals(24, actions.keySet().stream().filter(key -> key.matches("[0-9]{2}:00")).count());
        actions.get("23:00").accept(player);
        verify(prefs).remember(new SleepPreferences.Choice("custom", 23), true);
        verify(accelerator).sleepUntil(player, WakeTimes.clockTicks(23, 0));
        when(player.isSleeping()).thenReturn(false);
        actions.get("06:00").accept(player);
        verify(prefs, never()).remember(new SleepPreferences.Choice("custom", 6), true);
    }
}
