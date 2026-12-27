package at.vystorm.insomnia;

import Vystorm.vystorm_core._uiMethods.settings.SetupDefinition;
import Vystorm.vystorm_core._uiMethods.settings.SetupDefinition.Target;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Fresh installs start with every gameplay switch off (Core 0.84.0 reads the "gameplay" section of setup.yml). */
class SetupGameplayTest {
    static final Path RESOURCES = Path.of("src/main/resources");
    static final List<String> LANGUAGES = List.of("en", "de", "fr", "es", "it", "pt_br", "ru", "zh_cn", "nl", "pl", "id", "ja", "ko", "tr", "vi", "el");

    /** Everything that changes how the game plays. */
    static final List<String> GAMEPLAY = List.of(
            "fatigue.enabled", "activity.enabled", "stimulants.enabled", "rest.campfire.enabled", "rewards.second_wind.enabled",
            "sleep.enabled", "sleep.daytime.enabled", "sleep.acceleration.enabled", "sleep.acceleration.daytime",
            "sleep.cancel_vanilla_night_skip", "sleep.quality.enabled", "sleep.quality.cozy.enabled", "rested.enabled",
            "hallucinations.enabled", "hallucinations.effects.yawn", "hallucinations.effects.heavy_eyelids",
            "hallucinations.effects.whispers", "hallucinations.effects.afterimage", "hallucinations.effects.watcher",
            "hallucinations.effects.nodding_off", "hallucinations.effects.door", "hallucinations.effects.shadow",
            "hallucinations.effects.footsteps", "hallucinations.effects.creeper", "hallucinations.effects.darkness",
            "hallucinations.effects.blindness", "hallucinations.effects.sight_loss", "microsleep.enabled", "microsleep.unannounced",
            "insomnia_mobs.enabled", "dream.enabled", "dream.quests.enabled", "dream.companions.enabled", "dream.weekly.enabled",
            "dream.towers.effects", "dream.world.dungeons_enabled", "dream.world.ambient_light", "dream.world.sky_islands.enabled",
            "dream.world.natural_accents.enabled", "dream.world.natural_objects.enabled", "dream.world.decorations.enabled");

    /** Booleans that stay as shipped: menus, admin tools, info, comfort, exclusions and optional integrations. */
    static final List<String> NOT_GAMEPLAY = List.of(
            "debt_reminder.enabled", "fatigue.exclude_creative", "fatigue.exclude_spectator", "fatigue.pause-afk.enabled",
            "sleep.wake_summary", "sleep.dialog.enabled", "sleep.dialog.day_naps", "sleep.dialog.custom_time",
            "sleep.acceleration.action_bar", "sleep.acceleration.ignore_afk", "player_menu.enabled", "player_menu.show_stage_to_players", "integrations.cityclaim",
            "integrations.bloodmoon", "menu.enabled", "admin_tools.enabled", "client_hud.enabled", "web_page.enabled",
            "tutorial.enabled", "rankings.enabled");

    @Test void theFatigueQuestionOnlyRefinesTheSpeed() throws Exception {
        var setup = SetupDefinition.fromResources(RESOURCES);
        var fatigue = setup.questions().stream().filter(q -> q.id().equals("fatigue")).findFirst().orElseThrow();
        for (var option : fatigue.options())
            assertFalse(option.set().containsKey(new Target("config.yml", "fatigue.enabled")), option.id());
    }

    static SetupDefinition.Gameplay gameplay() throws Exception {
        return SetupDefinition.fromResources(RESOURCES).gameplay();
    }

    @Test void declaresEveryGameplaySwitch() throws Exception {
        var gameplay = gameplay();
        assertFalse(gameplay.groups().isEmpty());
        for (String path : GAMEPLAY)
            assertTrue(gameplay.switches().contains(new Target("config.yml", path)), path);
        assertEquals(GAMEPLAY.size(), gameplay.switches().size(), "no switch outside the list");
    }

    @Test void freshInstallHasEverySwitchOff() throws Exception {
        var inert = gameplay().inertValues();
        for (String path : GAMEPLAY) assertEquals(false, inert.get(new Target("config.yml", path)), path);
    }

    @Test void everyBooleanOfTheShippedConfigIsDecided() {
        var config = YamlConfiguration.loadConfiguration(RESOURCES.resolve("config.yml").toFile());
        Set<String> decided = new HashSet<>(GAMEPLAY);
        decided.addAll(NOT_GAMEPLAY);
        for (String key : config.getKeys(true))
            if (config.isBoolean(key)) assertTrue(decided.contains(key), "new boolean, decide gameplay or not: " + key);
        for (String key : NOT_GAMEPLAY) assertTrue(config.isBoolean(key), "stale entry: " + key);
    }

    @Test void groupsAndPresetsAreComplete() throws Exception {
        var gameplay = gameplay();
        Set<String> ids = new HashSet<>();
        for (var group : gameplay.groups()) {
            assertTrue(ids.add(group.id()), group.id());
            for (String lang : LANGUAGES) {
                assertFalse(group.label().getOrDefault(lang, "").isBlank(), group.id() + " label " + lang);
                assertFalse(group.description().getOrDefault(lang, "").isBlank(), group.id() + " description " + lang);
            }
        }
        assertTrue(gameplay.groups().stream().anyMatch(SetupDefinition.Group::recommended));
        assertFalse(gameplay.presets().isEmpty());
        for (var preset : gameplay.presets()) {
            for (String lang : LANGUAGES) assertFalse(preset.label().getOrDefault(lang, "").isBlank(), preset.id() + " " + lang);
            for (String group : preset.groups()) assertTrue(ids.contains(group), preset.id() + " -> " + group);
        }
        assertEquals(Set.of("fatigue", "sleep"), Set.copyOf(gameplay.preset("gentle").groups()));
    }
}
