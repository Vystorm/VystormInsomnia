package at.vystorm.insomnia.config;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import at.vystorm.insomnia.service.Effect;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** config_version 4 (0.33.0): the hard effects go off once, with the backup; an admin's own choice stays. */
class CalmEffectsMigrationTest {
    @TempDir Path folder;
    private JavaPlugin plugin;
    private final List<String> log = new ArrayList<>();

    private static InputStream resource(String name) {
        return Objects.requireNonNull(CalmEffectsMigrationTest.class.getClassLoader().getResourceAsStream(name), name);
    }

    @BeforeEach void setUp() throws Exception {
        for (String name : List.of("config.yml", "stimulants.yml", "mobs.yml"))
            Files.copy(resource(name), folder.resolve(name), StandardCopyOption.REPLACE_EXISTING);
        plugin = mock(JavaPlugin.class);
        when(plugin.getDataFolder()).thenReturn(folder.toFile());
        when(plugin.getResource("config.yml")).thenAnswer(ignored -> resource("config.yml"));
        Logger logger = Logger.getAnonymousLogger();
        logger.setUseParentHandlers(false);
        logger.addHandler(new Handler() {
            @Override public void publish(LogRecord record) { log.add(record.getMessage()); }
            @Override public void flush() { }
            @Override public void close() { }
        });
        when(plugin.getLogger()).thenReturn(logger);
    }

    /** The file a server of 0.32.0 (version 2) or of the first 0.33.0 candidate (version 3) has: every effect on. */
    private YamlConfiguration oldFile(int version) {
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(new java.io.InputStreamReader(resource("config.yml"), StandardCharsets.UTF_8));
        yaml.set("config_version", version);
        for (Effect effect : Effect.values()) {
            if (effect.legacy()) yaml.set("hallucinations.effects." + effect.id(), true);
            else {
                yaml.set("hallucinations.effects." + effect.id(), null);
                yaml.set("hallucinations.weights." + effect.id(), null);
            }
        }
        yaml.set("hallucinations.chance_tired", null);
        yaml.set("hallucinations.whispers", null);
        yaml.set("microsleep.unannounced", null);
        yaml.set("microsleep.duration_max_seconds", 4);
        yaml.set("rewards", null);
        if (version < 3) yaml.set("fatigue.slowdown", null);
        return yaml;
    }

    private void write(YamlConfiguration yaml) throws Exception { yaml.save(folder.resolve("config.yml").toFile()); }

    private YamlConfiguration saved() { return YamlConfiguration.loadConfiguration(folder.resolve("config.yml").toFile()); }

    @Test void aServerOnTheOldDefaultsGetsTheCalmSetOnceWithTheBackup() throws Exception {
        write(oldFile(3));
        byte[] before = Files.readAllBytes(folder.resolve("config.yml"));
        InsomniaConfig config = new InsomniaConfig(plugin, Vystorm.vystorm_core.config.YamlFilesInterface.DEFAULT);
        for (Effect hard : Effect.HARD) assertFalse(config.hallucinationEffectEnabled(hard.id()), hard.id());
        for (Effect effect : Effect.values()) if (effect.defaultOn()) assertTrue(config.hallucinationEffectEnabled(effect.id()), effect.id());
        assertFalse(config.microsleepUnannounced());
        assertEquals(2, config.microsleepMaxSeconds());
        assertTrue(config.secondWindEnabled());
        assertArrayEquals(before, Files.readAllBytes(folder.resolve(InsomniaConfig.PACE_BACKUP)));
        YamlConfiguration saved = saved();
        assertEquals(4, saved.getInt("config_version"));
        assertFalse(saved.getBoolean("hallucinations.effects.creeper", true));
        assertTrue(saved.getBoolean("hallucinations.effects.watcher"));
        assertEquals(0.03, saved.getDouble("hallucinations.chance_tired"), 1e-9);
        assertEquals("minecraft:entity.fox.sleep", config.cue("yawn").key(), "the silent pack yawn of 0.32.0 becomes a vanilla sound");
        assertTrue(log.stream().anyMatch(l -> l.startsWith("Hallucinations: the hard effects")), log.toString());
        assertTrue(log.stream().noneMatch(l -> l.startsWith("Fatigue pace")), "a version 3 file already has its pace line");

        // the admin switches the creeper back on: the next reload and restart leave it alone
        saved.set("hallucinations.effects.creeper", true);
        saved.save(folder.resolve("config.yml").toFile());
        config.reload();
        assertTrue(config.hallucinationEffectEnabled("creeper"));
        assertTrue(new InsomniaConfig(plugin, Vystorm.vystorm_core.config.YamlFilesInterface.DEFAULT).hallucinationEffectEnabled("creeper"));
    }

    @Test void aReleasedServerGetsThePaceAndTheCalmSetInOneStep() throws Exception {
        write(oldFile(2));
        InsomniaConfig config = new InsomniaConfig(plugin, Vystorm.vystorm_core.config.YamlFilesInterface.DEFAULT);
        assertEquals(2.5, config.slowdown(), 1e-9);
        assertFalse(config.hallucinationEffectEnabled("blindness"));
        assertTrue(log.stream().anyMatch(l -> l.startsWith("Fatigue pace")));
        assertTrue(log.stream().anyMatch(l -> l.startsWith("Hallucinations: the hard effects")));
    }

    @Test void anAdminsOwnChoiceStays() throws Exception {
        YamlConfiguration old = oldFile(3);
        old.set("hallucinations.weights.creeper", 30);      // tuned: they want the creeper
        old.set("hallucinations.effects.footsteps", false); // already off
        old.set("hallucinations.effects.door", false);      // a soft one turned off
        old.set("microsleep.duration_max_seconds", 6);      // own microsleep length
        write(old);
        InsomniaConfig config = new InsomniaConfig(plugin, Vystorm.vystorm_core.config.YamlFilesInterface.DEFAULT);
        assertTrue(config.hallucinationEffectEnabled("creeper"), "own weight: kept on");
        assertEquals(30, config.hallucinationWeight("creeper", 1));
        assertFalse(config.hallucinationEffectEnabled("footsteps"));
        assertFalse(config.hallucinationEffectEnabled("door"), "a switch the admin set stays");
        assertFalse(config.hallucinationEffectEnabled("sight_loss"));
        assertEquals(6, config.microsleepMaxSeconds());
        assertTrue(log.stream().anyMatch(l -> l.contains("Kept on because you gave them an own weight: creeper")), log.toString());
    }

    @Test void migrateRunsOnceAndAFreshConfigIsLeftAlone() {
        var yaml = new YamlConfiguration();
        yaml.set("config_version", 3);
        yaml.set("fatigue.slowdown", 2.5);
        List<String> kept = new ArrayList<>();
        assertTrue(InsomniaConfig.migrate(yaml, kept));
        assertTrue(kept.isEmpty());
        assertFalse(yaml.getBoolean("hallucinations.effects.sight_loss", true));
        assertFalse(InsomniaConfig.migrate(yaml), "runs once");

        InsomniaConfig fresh = new InsomniaConfig(plugin, Vystorm.vystorm_core.config.YamlFilesInterface.DEFAULT);
        assertFalse(Files.exists(folder.resolve(InsomniaConfig.PACE_BACKUP)), "the shipped file is current");
        assertFalse(fresh.hallucinationEffectEnabled("creeper"));
        assertTrue(fresh.hallucinationEffectEnabled("heavy_eyelids"));
    }

    @Test void withoutTheKeysTheCodeDefaultsMatchTheShippedFile() {
        YamlConfiguration shipped = YamlConfiguration.loadConfiguration(new java.io.InputStreamReader(resource("config.yml"), StandardCharsets.UTF_8));
        for (Effect effect : Effect.values()) {
            assertEquals(effect.defaultOn(), shipped.getBoolean("hallucinations.effects." + effect.id()), effect.id());
            assertEquals(effect.defaultWeight(), shipped.getInt("hallucinations.weights." + effect.id()), effect.id());
        }
    }
}
