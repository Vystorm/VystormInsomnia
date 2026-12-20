package at.vystorm.insomnia.ui;

import Vystorm.vystorm_core.API;
import Vystorm.vystorm_core.compat.dialog.DialogRequest;
import Vystorm.vystorm_core.compat.dialog.DialogResponseView;
import Vystorm.vystorm_core.lang.Lang;
import at.vystorm.insomnia.config.InsomniaConfig;
import at.vystorm.insomnia.dream.DreamService;
import at.vystorm.insomnia.model.PlayerFatigueState;
import at.vystorm.insomnia.service.*;
import at.vystorm.insomnia.testutil.TestServer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class QualityOfLifeMenuTest {
    private final API api = mock(API.class, RETURNS_DEEP_STUBS);
    private final Plugin plugin = mock(Plugin.class);
    private final Player viewer = mock(Player.class);
    private Messages texts;
    private DialogRequest dialog;
    private Runnable confirm;
    private Runnable cancel;
    private String description;

    @BeforeEach void setup() throws Exception {
        try (var file = getClass().getResourceAsStream("/lang/en.yml")) {
            texts = new Messages(Lang.create("VystormInsomnia", Map.of("en", new String(file.readAllBytes(), StandardCharsets.UTF_8))));
        }
        when(viewer.locale()).thenReturn(Locale.US);
        when(viewer.isOnline()).thenReturn(true);
        when(viewer.hasPermission(anyString())).thenReturn(true);
        when(viewer.getUniqueId()).thenReturn(UUID.randomUUID());
        var dialogs = api.dialogs();
        doAnswer(call -> {
            description = call.getArgument(3);
            confirm = call.getArgument(4);
            cancel = call.getArgument(5);
            return null;
        }).when(dialogs).confirm(eq(plugin), eq(viewer), anyString(), anyString(), any(), any(), any());
        doAnswer(call -> { dialog = call.getArgument(2); return null; })
                .when(dialogs).open(eq(plugin), eq(viewer), any(DialogRequest.class));
    }

    private List<String> buttons() {
        return dialog.buttons().stream().map(b -> PlainTextComponentSerializer.plainText().serialize(b.label())).toList();
    }

    private void click(String contains) {
        var labels = buttons();
        int index = labels.indexOf(labels.stream().filter(s -> s.contains(contains)).findFirst().orElseThrow(() -> new AssertionError(labels)));
        dialog.buttons().get(index).action().accept(viewer, null);
    }

    @Test void statusPanelAndFallbackShowSharedContextAndGateTheOverview() {
        var fatigue = mock(FatigueService.class);
        var rested = mock(RestedBonusService.class);
        var sleep = mock(SleepService.class);
        UUID id = viewer.getUniqueId();
        var state = new PlayerFatigueState(id, 0);
        when(fatigue.ready(id)).thenReturn(true);
        when(fatigue.require(id)).thenReturn(state);
        when(fatigue.state(id)).thenReturn(Optional.of(state));
        when(plugin.getName()).thenReturn("Insomnia");
        when(api.lang().core()).thenReturn(texts.lang());
        var menu = new InsomniaMenu(plugin, api, texts, fatigue, sleep, rested, () -> {});
        var overview = new FatigueOverview(plugin, api, texts, fatigue, sleep, rested, null);
        var enabled = new java.util.concurrent.atomic.AtomicBoolean(true);
        overview.enabledWhen(enabled::get);
        menu.overview(overview);
        menu.context((s, p) -> List.of("Spectator pause"));
        var panel = new FatiguePanel(plugin, api, texts, fatigue, sleep, rested);
        panel.menu(menu);
        var ctx = mock(Vystorm.vystorm_core.panel.PanelContext.class);
        when(ctx.player()).thenReturn(viewer);
        when(ctx.text(anyString())).thenAnswer(call -> call.getArgument(0));
        when(ctx.text(anyString(), any(Object[].class))).thenAnswer(call -> call.getArgument(0));
        for (boolean tools : List.of(true, false)) {
            enabled.set(tools);
            var view = Vystorm.vystorm_core.panel.PanelTesting.render(panel.render(ctx));
            assertTrue(view.toString().contains("Spectator pause"));
            assertTrue(Vystorm.vystorm_core.panel.PanelTesting.find(view, "views").toString().contains("\"id\":\"home\""), view.toString()); // 0.39.0: Hub is a tab that opens Core's menu
            assertEquals(tools, Vystorm.vystorm_core.panel.PanelTesting.find(view, "overview") != null);
            menu.open(viewer);
            assertTrue(dialog.body().stream().anyMatch(b -> PlainTextComponentSerializer.plainText()
                    .serialize(b.contents()).contains("Spectator pause")));
            assertEquals(tools, buttons().contains("All players"));
        }
    }

    @Test void dreamButtonsUseLiveServicesAndPouchRequiresWaking() {
        var config = mock(InsomniaConfig.class);
        when(config.menuEnabled()).thenReturn(true);
        when(config.dreamEnabled()).thenReturn(true);
        when(config.dreamWeeklyEnabled()).thenReturn(true);
        when(config.dreamCompanionsEnabled()).thenReturn(true);
        var dreams = mock(DreamService.class);
        when(dreams.hasKeep()).thenReturn(true);
        when(dreams.questActions(viewer)).thenReturn(List.of("status", "mercy"));
        when(dreams.companionNames(viewer, true)).thenReturn(List.of("Sam"));
        when(dreams.companionNames(viewer, false)).thenReturn(List.of("Alex"));
        var menu = new DreamMenu(plugin, api, texts, dreams, config, mock(InsomniaMenu.class));
        menu.open(viewer);
        click("Quest");
        click("mercy");
        verify(dreams).quest(viewer, "mercy");
        menu.open(viewer);
        click("Weekly Nightmare");
        verify(dreams).weeklyLines(viewer);
        menu.open(viewer);
        click("Companions");
        click("Invite Alex");
        click("Join Sam");
        click("leave");
        verify(dreams).invite(viewer, "Alex");
        verify(dreams).join(viewer, "Sam");
        verify(dreams).leaveShared(viewer);
        menu.open(viewer);
        when(dreams.claim(viewer)).thenReturn(Vystorm.vystorm_core.item.RewardPouch.ClaimResult.DELIVERED);
        click("Dream Pouch");
        click("Claim one");
        verify(dreams).claim(viewer);
        assertTrue(dialog.body().stream().anyMatch(line -> PlainTextComponentSerializer.plainText()
                .serialize(line.contents()).contains("delivered")));
        when(dreams.inDream(viewer.getUniqueId())).thenReturn(true);
        click("Claim one");
        verify(dreams, times(1)).claim(viewer);
        assertFalse(buttons().contains("Claim one reward"));
    }

    @Test void searchAndPageSurviveDetailsAndResetsRecheckTheSwitch() {
        var server = TestServer.fresh();
        List<Player> players = new ArrayList<>();
        var fatigue = mock(FatigueService.class);
        var sleep = mock(SleepService.class);
        for (int i = 0; i < 42; i++) {
            var player = mock(Player.class);
            UUID id = UUID.randomUUID();
            when(player.getUniqueId()).thenReturn(id);
            when(player.getName()).thenReturn(i == 41 ? "Excluded" : String.format("Test%02d", i));
            var state = new PlayerFatigueState(id, 0);
            state.sleepDebt(31);
            when(fatigue.state(id)).thenReturn(Optional.of(state));
            when(fatigue.require(id)).thenReturn(state);
            when(fatigue.ready(id)).thenReturn(true);
            when(server.getPlayer(id)).thenReturn(player);
            players.add(player);
        }
        when(server.getOnlinePlayers()).thenAnswer(call -> players);
        var overview = new FatigueOverview(plugin, api, texts, fatigue, sleep, mock(RestedBonusService.class), null);
        var enabled = new java.util.concurrent.atomic.AtomicBoolean(true);
        overview.enabledWhen(enabled::get);
        overview.open(viewer);
        var response = mock(DialogResponseView.class);
        when(response.getText("filter")).thenReturn("tEsT");
        dialog.buttons().get(buttons().indexOf("Search by name")).action().accept(viewer, response);
        click("Next page");
        assertFalse(buttons().toString().contains("Test39"));
        click("Test40");
        click("Clear sleep debt");
        UUID target = players.get(40).getUniqueId();
        assertTrue(description.contains("Test40") && description.contains("31.0"), description);
        verify(fatigue, never()).setDebt(any(), anyDouble());
        cancel.run();
        click("Clear sleep debt");
        confirm.run();
        verify(fatigue).setDebt(target, 0);
        click("Fully rest");
        enabled.set(false);
        confirm.run();
        verify(sleep, never()).forceRest(any(), anyLong());
        enabled.set(true);
        cancel.run();
        click("Fully rest");
        confirm.run();
        verify(sleep).forceRest(eq(players.get(40)), anyLong());
        click(texts.plain(viewer, "overview.back"));
        assertTrue(buttons().toString().contains("Test40"));
        assertFalse(buttons().toString().contains("Test39"));
        assertEquals("tEsT", dialog.inputs().getFirst().initial());
    }
}
