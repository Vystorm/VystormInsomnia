package at.vystorm.insomnia.ui;

import Vystorm.vystorm_core.lang.Lang;
import Vystorm.vystorm_core.panel.Panel;
import Vystorm.vystorm_core.panel.PanelContext;
import Vystorm.vystorm_core.panel.PanelTesting;
import Vystorm.vystorm_core.panel.Ui;
import at.vystorm.insomnia.service.PlayerInsightHistory;
import com.google.gson.JsonObject;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/** The History and Hallucinations tabs of the fatigue panel (0.33.0). */
class FatiguePanelHistoryTest {
    private static final String[] LANGUAGES = {"en", "de", "fr", "es", "it", "pt_br", "ru", "zh_cn", "nl", "pl", "id", "ja", "ko", "tr", "vi", "el"};
    private static final long NOW = 10 * 60_000L;
    private static final List<PlayerInsightHistory.Entry> RECENT = List.of(
            new PlayerInsightHistory.Entry(0, 20, 5, "sample"),
            new PlayerInsightHistory.Entry(2 * 60_000L, 40, 10, "stimulant:coffee"),
            new PlayerInsightHistory.Entry(7 * 60_000L, 81, 30, "hallucination:shadow:overmuedet:fatigue=81.0:debt=30.0"),
            new PlayerInsightHistory.Entry(9 * 60_000L, 82, 31, "sleep_started"));

    private static Lang lang() throws Exception {
        Map<String, String> files = new HashMap<>();
        for (String code : LANGUAGES)
            try (var in = FatiguePanelHistoryTest.class.getResourceAsStream("/lang/" + code + ".yml")) {
                files.put(code, new String(in.readAllBytes(), StandardCharsets.UTF_8));
            }
        return Lang.create("insomnia", files);
    }

    private static Player player(String code) {
        Player player = mock(Player.class);
        when(player.getLocale()).thenReturn(code.equals("pt_br") ? "pt_br" : code.equals("zh_cn") ? "zh_cn" : code + "_" + code);
        return player;
    }

    private static PanelContext context(Lang lang, String code) {
        PanelContext ctx = mock(PanelContext.class);
        when(ctx.text(anyString(), any(Object[].class))).thenAnswer(call -> {
            Object[] args = call.getArguments();
            return lang.plain(code, (String) args[0], java.util.Arrays.copyOfRange(args, 1, args.length));
        });
        when(ctx.text(anyString())).thenAnswer(call -> lang.plain(code, call.getArgument(0)));
        return ctx;
    }

    @Test
    void givenHistory_whenLinesBuilt_thenNewestFirstAndTriggersOnlyHallucinations() throws Exception {
        Messages texts = new Messages(lang());
        Player player = player("en");
        List<String> all = FatiguePanel.historyLines(texts, player, RECENT, false, NOW);
        assertEquals(4, all.size());
        assertTrue(all.get(0).startsWith("1 min ago") && all.get(0).contains("sleep started"), all.get(0));
        assertTrue(all.get(1).contains("Hallucination: shadow") && all.get(1).contains("fatigue 81.0%"), all.get(1));
        assertTrue(all.get(2).contains("stimulant used: coffee"), all.get(2));
        assertTrue(all.get(3).startsWith("10 min ago") && all.get(3).contains("fatigue 20.0%") && all.get(3).contains("sleep debt 5.0%"), all.get(3));
        List<String> triggers = FatiguePanel.historyLines(texts, player, RECENT, true, NOW);
        assertEquals(1, triggers.size());
        assertFalse(triggers.getFirst().contains("&"), "plain text, no colour codes");
        assertEquals(List.of(), FatiguePanel.historyLines(texts, player, List.of(), false, NOW));
    }

    @Test
    void givenTabs_whenRendered_thenStatusHistoryAndHallucinationsAreTabs() throws Exception {
        Lang lang = lang();
        PanelContext ctx = context(lang, "en");
        JsonObject doc = PanelTesting.render(Panel.page("Fatigue").children(
                FatiguePanel.tabs(ctx, Ui.text("status body").id("status-body"), List.of("line one", "line two"), List.of())));
        for (String id : List.of("views", "status-body", "history-list", "triggers-list", "triggers-list-empty"))
            assertNotNull(PanelTesting.find(doc, id), id);
        assertNull(PanelTesting.find(doc, "history-list-empty"));
        String text = doc.toString();
        assertTrue(text.contains("line one") && text.contains("line two") && text.contains("No hallucinations recorded this session."), text);
        assertTrue(text.contains("History") && text.contains("Visions"), text);
    }

    @Test
    void givenSevenLanguages_whenTabsRendered_thenTranslatedAndShort() throws Exception {
        Lang lang = lang();
        for (String code : LANGUAGES) {
            for (String key : List.of("panel.tab-status", "panel.tab-history", "panel.tab-visions", "panel.tab-dreams", "panel.tab-hub", "panel.rested")) {
                String label = lang.plain(code, key);
                assertFalse(label.equals(key) || label.isBlank(), code + " " + key);
                assertTrue(label.length() <= 10, code + " " + key + " " + label);
            }
            String line = lang.plain(code, "panel.history-entry", "minutes", 3, "fatigue", "1.0", "debt", "2.0", "event", "E");
            assertTrue(line.contains("3") && line.contains("1.0") && line.contains("2.0") && line.contains("E"), code + " " + line);
            if (!code.equals("en")) assertNotEquals(lang.plain("en", "panel.tab-history").toLowerCase(Locale.ROOT),
                    lang.plain(code, "panel.tab-history").toLowerCase(Locale.ROOT), code);
        }
    }
}
