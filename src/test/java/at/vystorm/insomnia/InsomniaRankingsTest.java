package at.vystorm.insomnia;

import static org.junit.jupiter.api.Assertions.*;

import Vystorm.vystorm_core._advancedMethods.placeholderHandler.PlaceholderRanking;
import Vystorm.vystorm_core._advancedMethods.placeholderHandler.PlaceholderTesting;
import Vystorm.vystorm_core._advancedMethods.placeholderHandler.RankingSource;
import Vystorm.vystorm_core.storage.VersionedStore;
import at.vystorm.insomnia.service.SleepCounts;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The rankings sleep:nights and sleep:dreams (0.32.0, Core 0.67.0) in the plugin's namespace sleep. */
class InsomniaRankingsTest {
    private static final List<String> LANGUAGES = List.of("en", "de", "fr", "es", "it", "pt_br", "ru", "zh_cn", "nl", "pl", "id", "ja", "ko", "tr", "vi", "el");
    private static final UUID ALEX = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID SAM = UUID.fromString("00000000-0000-0000-0000-00000000000b");
    private static final UUID KIM = UUID.fromString("00000000-0000-0000-0000-00000000000c");

    static final class Memory implements VersionedStore.Backend {
        String raw;
        public String read() { return raw; }
        public void write(String s) { raw = s; }
        SleepCounts open() { return new SleepCounts(new VersionedStore<>(this, SleepCounts.Data.class, 1, Map.of(), SleepCounts.Data::new, null), () -> true); }
    }

    private SleepCounts counts;
    private PlaceholderTesting placeholders;
    private Plugin plugin;
    private final List<String> reported = new ArrayList<>();

    @BeforeEach void fixture() {
        Memory disk = new Memory();
        SleepCounts write = disk.open();
        for (int i = 0; i < 1234; i++) write.night(KIM, "Kim");
        for (int i = 0; i < 5; i++) write.night(ALEX, "Alex");
        write.night(SAM, "Sam");
        write.dream(SAM, "Sam"); write.dream(SAM, "Sam"); write.dream(ALEX, "Alex");
        write.flush();
        counts = disk.open();                         // a restart; nobody online
        placeholders = PlaceholderTesting.detached();
        plugin = PlaceholderTesting.plugin("VystormInsomnia");
    }

    private void apply(boolean core, boolean on, boolean sleep, boolean dream) {
        InsomniaPlaceholders.rankings(placeholders.placeholders(), plugin, core, on, sleep, dream, counts, null, reported::add);
    }

    private List<String> ids() { return placeholders.rankings().stream().map(PlaceholderRanking::id).sorted().toList(); }

    @Test void givenTheFixture_whenDeclared_thenBothRankingsInTheSleepNamespaceWithOrderAndValues() {
        apply(true, true, true, true);
        assertEquals(List.of("sleep:dreams", "sleep:nights"), ids());
        List<RankingSource.Row> nights = placeholders.top("sleep:nights", 10);
        assertEquals(List.of(KIM, ALEX, SAM), nights.stream().map(RankingSource.Row::player).toList());
        assertEquals(List.of(1234.0, 5.0, 1.0), nights.stream().map(RankingSource.Row::value).toList());
        assertEquals(List.of(SAM, ALEX), placeholders.top("sleep:dreams", 10).stream().map(RankingSource.Row::player).toList(), "Kim never dreamed");
        assertEquals("Kim", placeholders.resolve(null, "%vystorm_sleep_top_nights_1_name%"));
        assertEquals("1,234", placeholders.resolve(null, "%vystorm_sleep_top_nights_1_value%"));
        assertEquals("1.234", placeholders.language("de").resolve(null, "{sleep:top_nights:1:value}"));
        assertEquals("Sam", placeholders.resolve(null, "{sleep:top_dreams:1:name}"));
        assertEquals("rankings.nights.label", placeholders.ranking("sleep:nights").orElseThrow().info().label());
        assertEquals(List.of(), placeholders.warnings());
        assertEquals(List.of(), reported);
    }

    @Test void givenTheExistingSleepValues_whenRankingsAreAdded_thenBothResolve() {
        InsomniaPlaceholders.register(placeholders.placeholders(), plugin, null, new InsomniaPlaceholders.Source() {
            public boolean fatigueOn() { return true; }
            public boolean sleepOn() { return true; }
            public boolean restedOn() { return true; }
            public boolean stimulantsOn() { return true; }
            public at.vystorm.insomnia.model.PlayerFatigueState state(UUID player) { return null; }
            public boolean sleeping(UUID player) { return false; }
            public long restedMinutes(UUID player, long now) { return 0; }
            public String stageName(org.bukkit.entity.Player viewer, at.vystorm.insomnia.api.InsomniaStage stage) { return stage.name(); }
        });
        apply(true, true, true, true);
        assertEquals("Kim", placeholders.resolve(null, "%vystorm_sleep_top_nights_1_name%"));
        assertEquals(2, ids().size());
    }

    @Test void givenSwitchesOff_whenApplied_thenNotDeclaredOrRemovedOnReload() {
        apply(true, false, true, true);
        assertEquals(List.of(), ids());
        apply(true, true, true, true);
        assertEquals(2, ids().size());
        apply(true, true, false, true);
        assertEquals(List.of("sleep:dreams"), ids(), "sleep.enabled off: no nights ranking");
        apply(true, true, true, false);
        assertEquals(List.of("sleep:nights"), ids(), "dream.enabled off: no dreams ranking");
        apply(true, false, true, true);
        assertEquals(List.of(), ids(), "rankings.enabled off removes both");
    }

    @Test void givenACoreWithoutTheCapability_whenApplied_thenNoDeclarationAndNoError() {
        assertDoesNotThrow(() -> apply(false, true, true, true));
        assertEquals(List.of(), ids());
        assertDoesNotThrow(() -> InsomniaPlaceholders.rankings(null, plugin, true, true, true, true, counts, null, null));
        assertDoesNotThrow(() -> InsomniaPlaceholders.rankings(placeholders.placeholders(), plugin, true, true, true, true, null, null, null));
        assertEquals(List.of(), ids());
    }

    @Test void givenTheNamespaceOwnedByAnotherPlugin_whenApplied_thenReportedAndTheStartGoesOn() {
        placeholders.register(PlaceholderTesting.plugin("Other"), "sleep");
        assertDoesNotThrow(() -> apply(true, true, true, true));
        assertEquals(List.of(), ids());
        assertEquals(1, reported.size());
    }

    @Test void givenEveryLanguage_whenRead_thenRankingsAndTheirSwitchHaveTexts() {
        for (String code : LANGUAGES) {
            YamlConfiguration lang = YamlConfiguration.loadConfiguration(new File("src/main/resources/lang/" + code + ".yml"));
            for (String key : List.of("nights", "dreams"))
                for (String part : List.of("label", "description"))
                    assertFalse(lang.getString("rankings." + key + "." + part, "").isBlank(), code + " rankings." + key + "." + part);
            assertFalse(lang.getString("setting.rankings.enabled.label", "").isBlank(), code + " switch name");
            assertFalse(lang.getString("setting.rankings.enabled.desc", "").isBlank(), code + " switch description");
        }
        assertTrue(YamlConfiguration.loadConfiguration(new File("src/main/resources/config.yml")).getBoolean("rankings.enabled", false));
    }
}
