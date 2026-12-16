package at.vystorm.insomnia.sleep;

import Vystorm.vystorm_core.API;
import Vystorm.vystorm_core.compat.dialog.DialogRequest;
import Vystorm.vystorm_core.lang.Lang;
import at.vystorm.insomnia.config.InsomniaConfig;
import at.vystorm.insomnia.service.FatigueService;
import at.vystorm.insomnia.ui.Messages;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.player.PlayerBedLeaveEvent;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Bot test 2026-12-15: the sleep/nap question stayed on screen after the sleep ended (bed removed during a nap). When
 * the player leaves the bed for any reason, the still open question closes; an answered one is left alone.
 */
class SleepDialogCloseTest {
    @Test void givenAnOpenSleepQuestion_whenThePlayerLeavesTheBed_thenTheQuestionCloses() throws Exception {
        Fixture f = new Fixture();
        f.dialog.night(f.player);
        verify(f.api.dialogs()).open(eq(f.plugin), eq(f.player), any(DialogRequest.class));
        leaveBed(f.dialog, f.player);
        verify(f.api.dialogs()).close(f.player);
    }

    @Test void givenAnAnsweredSleepQuestion_whenThePlayerLeavesTheBed_thenNoOtherDialogIsClosed() throws Exception {
        Fixture f = new Fixture();
        f.dialog.night(f.player);
        ArgumentCaptor<DialogRequest> request = ArgumentCaptor.forClass(DialogRequest.class);
        verify(f.api.dialogs()).open(eq(f.plugin), eq(f.player), request.capture());
        request.getValue().cancel().run();                       // "Keep sleeping": the dialog is answered and gone
        leaveBed(f.dialog, f.player);
        verify(f.api.dialogs(), never()).close(f.player);
    }

    /** Calls every handler of the listener for the bed leave event, as Bukkit would. */
    private static void leaveBed(SleepDialog dialog, Player player) throws Exception {
        Block bed = mock(Block.class);
        PlayerBedLeaveEvent event = new PlayerBedLeaveEvent(player, bed, false);
        for (Method method : SleepDialog.class.getMethods())
            if (method.isAnnotationPresent(EventHandler.class) && method.getParameterCount() == 1
                    && method.getParameterTypes()[0].isAssignableFrom(PlayerBedLeaveEvent.class)) method.invoke(dialog, event);
    }

    private static final class Fixture {
        final API api = mock(API.class, RETURNS_DEEP_STUBS);
        final Plugin plugin = mock(Plugin.class);
        final Player player = mock(Player.class);
        final SleepDialog dialog;

        Fixture() throws Exception {
            var config = mock(InsomniaConfig.class);
            when(config.sleepDialogEnabled()).thenReturn(true);
            var accelerator = mock(SleepAccelerator.class);
            when(plugin.getName()).thenReturn("Insomnia");
            when(player.locale()).thenReturn(Locale.US);
            when(player.isSleeping()).thenReturn(true);
            when(player.getUniqueId()).thenReturn(UUID.randomUUID());
            World world = mock(World.class);
            when(player.getWorld()).thenReturn(world);
            when(api.compat().server().hasDialogs()).thenReturn(true);
            Messages texts;
            try (var file = getClass().getResourceAsStream("/lang/en.yml")) {
                texts = new Messages(Lang.create("Insomnia", Map.of("en", new String(file.readAllBytes(), StandardCharsets.UTF_8))));
            }
            dialog = spy(new SleepDialog(plugin, api, config, texts, accelerator, null, mock(FatigueService.class)));
            var prefs = mock(SleepPreferences.class);
            doReturn(prefs).when(dialog).prefs(player);
            when(prefs.mode()).thenReturn(SleepPreferences.Mode.ASK);
            when(prefs.choice()).thenReturn(new SleepPreferences.Choice("morning", 7));
        }
    }
}
