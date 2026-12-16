package at.vystorm.insomnia.command;

import Vystorm.vystorm_core.schedule.TaskGroup;
import at.vystorm.insomnia.Threads;
import at.vystorm.insomnia.config.InsomniaConfig;
import at.vystorm.insomnia.model.PlayerFatigueState;
import at.vystorm.insomnia.service.BedroomComfort;
import at.vystorm.insomnia.service.FatigueService;
import at.vystorm.insomnia.service.RestedBonusService;
import at.vystorm.insomnia.service.SleepService;
import at.vystorm.insomnia.testutil.FakePdc;
import at.vystorm.insomnia.testutil.TestServer;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Folia (2026-12, bot test): {@code /insomnia admin get <player>} from the console read the target's bed and room
 * (bedroom comfort) on the console thread. The status answers at once; the bed comfort line is read on the target's
 * thread and sent from there.
 */
class AdminGetThreadTest {
    @Test void givenFolia_whenTheConsoleAsksForASleeper_thenHisRoomIsReadOnHisThreadOnly() {
        var server = TestServer.fresh();
        InsomniaConfig config = at.vystorm.insomnia.SwitchDefaults.on(mock(InsomniaConfig.class));
        when(config.message(any(), anyString(), any(Object[].class))).thenReturn("status");
        when(config.cozyEnabled()).thenReturn(true);
        FatigueService fatigue = mock(FatigueService.class);
        SleepService sleep = mock(SleepService.class);
        BedroomComfort.Result comfort = mock(BedroomComfort.Result.class);
        Location bed = new Location(null, 0, 64, 0);
        when(sleep.comfortAt(bed)).thenReturn(comfort);
        when(sleep.cozyLine(any(), eq("status_cozy"), eq(comfort))).thenReturn("cozy");
        Player player = mock(Player.class);
        UUID id = UUID.randomUUID();
        when(player.getUniqueId()).thenReturn(id);
        when(player.getName()).thenReturn("Alex");
        when(player.isOnline()).thenReturn(true);
        when(player.isSleeping()).thenReturn(true);
        when(player.getLocation()).thenReturn(bed);
        FakePdc pdc = new FakePdc();
        when(player.getPersistentDataContainer()).thenReturn(pdc.container);
        when(server.getPlayerExact("Alex")).thenReturn(player);
        PlayerFatigueState state = new PlayerFatigueState(id, 0);
        when(fatigue.ready(id)).thenReturn(true);
        when(fatigue.require(id)).thenReturn(state);
        InsomniaCommand command = new InsomniaCommand(config, fatigue, sleep, null, null, mock(RestedBonusService.class), () -> {}, null);
        CommandSender console = mock(CommandSender.class);
        when(console.hasPermission(InsomniaCommand.ADMIN)).thenReturn(true);
        TaskGroup group = mock(TaskGroup.class);
        ArgumentCaptor<Runnable> queued = ArgumentCaptor.forClass(Runnable.class);
        try (var groups = mockStatic(TaskGroup.class)) {
            groups.when(TaskGroup::regionThreaded).thenReturn(true);
            groups.when(() -> TaskGroup.owns(player)).thenReturn(false);   // the console thread does not own him
            Threads.use(group);
            command.execute(console, "insomnia", "admin", "get", "Alex");
            verify(console, atLeastOnce()).sendMessage(contains("status"));  // the answer comes at once
            verify(sleep, never()).comfortAt(any());                        // his room is not read here
            verify(console, never()).sendMessage("cozy");
            verify(group).runFor(eq(player), queued.capture());
            queued.getValue().run();                                        // his thread
            verify(sleep).comfortAt(bed);
            verify(console).sendMessage("cozy");
        } finally {
            Threads.use(null);
        }
    }
}
