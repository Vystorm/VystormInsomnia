package at.vystorm.insomnia.config;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Objects;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** fatigue.slowdown (0.33.0): one value for the whole pace, and the one-time update of existing config files. */
class FatiguePaceTest {
    @TempDir Path folder;
    private JavaPlugin plugin;

    private static InputStream resource(String name) {
        return Objects.requireNonNull(FatiguePaceTest.class.getClassLoader().getResourceAsStream(name), name);
    }

    @BeforeEach void setUp() throws Exception {
        for (String name : List.of("config.yml", "stimulants.yml", "mobs.yml"))
            Files.copy(resource(name), folder.resolve(name), StandardCopyOption.REPLACE_EXISTING);
        plugin = mock(JavaPlugin.class);
        when(plugin.getDataFolder()).thenReturn(folder.toFile());
        when(plugin.getResource("config.yml")).thenAnswer(ignored -> resource("config.yml"));
        when(plugin.getLogger()).thenReturn(java.util.logging.Logger.getAnonymousLogger());
    }

    /** The 0.32.0 file: config_version 2 with the default rates and no slowdown. */
    private void writeReleasedConfig(double base, double debt) throws Exception {
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(
                new java.io.InputStreamReader(resource("config.yml"), StandardCharsets.UTF_8));
        yaml.set("config_version", 2);
        yaml.set("fatigue.slowdown", null);
        yaml.set("fatigue.base_per_minute", base);
        yaml.set("fatigue.debt_per_minute", debt);
        yaml.save(folder.resolve("config.yml").toFile());
    }

    @Test void theBundledDefaultsMakePlayersTired2Point5TimesSlower() {
        InsomniaConfig config = new InsomniaConfig(plugin, Vystorm.vystorm_core.config.YamlFilesInterface.DEFAULT);
        assertEquals(2.5, config.slowdown(), 1e-9);
        assertEquals(0.05, config.baseFatiguePerMinute(), 1e-9);
        assertEquals(0.035, config.debtPerMinute(), 1e-9);
        assertFalse(Files.exists(folder.resolve(InsomniaConfig.PACE_BACKUP)), "a current file is not backed up");
    }

    @Test void pacedDividesAndKeepsTheSlowdownInItsRange() {
        assertEquals(0.125, InsomniaConfig.paced(0.125, 1.0), 1e-12);
        assertEquals(0.0625, InsomniaConfig.paced(0.125, 2.0), 1e-12);
        assertEquals(0.125 / 3.0, InsomniaConfig.paced(0.125, 3.0), 1e-12);
        assertEquals(0.25, InsomniaConfig.paced(0.125, 0.1), 1e-12, "below 0.5 counts as 0.5");
        assertEquals(0.0125, InsomniaConfig.paced(0.125, 50.0), 1e-12, "above 10 counts as 10");
        assertEquals(0.125, InsomniaConfig.paced(0.125, Double.NaN), 1e-12);
    }

    @Test void aSlowdownOutsideItsRangeIsRefused() {
        for (Object value : List.of(0.4, 10.5, "fast")) {
            var yaml = new YamlConfiguration();
            yaml.set("fatigue.slowdown", value);
            assertTrue(InsomniaConfig.validate(yaml).stream().anyMatch(e -> e.startsWith("fatigue.slowdown")), String.valueOf(value));
        }
        var ok = new YamlConfiguration();
        ok.set("fatigue.slowdown", 3);
        assertTrue(InsomniaConfig.validate(ok).stream().noneMatch(e -> e.startsWith("fatigue.slowdown")));
    }

    @Test void aReleasedConfigWithTheOldDefaultsGetsTheNewPaceOnceWithABackup() throws Exception {
        writeReleasedConfig(0.125, 0.0875);
        byte[] before = Files.readAllBytes(folder.resolve("config.yml"));
        InsomniaConfig config = new InsomniaConfig(plugin, Vystorm.vystorm_core.config.YamlFilesInterface.DEFAULT);
        assertEquals(2.5, config.slowdown(), 1e-9);
        assertEquals(0.05, config.baseFatiguePerMinute(), 1e-9);
        assertArrayEquals(before, Files.readAllBytes(folder.resolve(InsomniaConfig.PACE_BACKUP)));
        YamlConfiguration saved = YamlConfiguration.loadConfiguration(folder.resolve("config.yml").toFile());
        assertEquals(InsomniaConfig.CONFIG_VERSION, saved.getInt("config_version"));
        assertEquals(2.5, saved.getDouble("fatigue.slowdown"), 1e-9);

        // the admin sets the old pace back: the next reload and restart leave it alone
        saved.set("fatigue.slowdown", 1.0);
        saved.save(folder.resolve("config.yml").toFile());
        config.reload();
        assertEquals(1.0, config.slowdown(), 1e-9);
        assertEquals(0.125, new InsomniaConfig(plugin, Vystorm.vystorm_core.config.YamlFilesInterface.DEFAULT).baseFatiguePerMinute(), 1e-9);
    }

    @Test void aReleasedConfigWithOwnRatesKeepsItsPace() throws Exception {
        writeReleasedConfig(0.25, 0.0875);
        InsomniaConfig config = new InsomniaConfig(plugin, Vystorm.vystorm_core.config.YamlFilesInterface.DEFAULT);
        assertEquals(1.0, config.slowdown(), 1e-9);
        assertEquals(0.25, config.baseFatiguePerMinute(), 1e-9);
        assertEquals(0.0875, config.debtPerMinute(), 1e-9);
        assertTrue(Files.exists(folder.resolve(InsomniaConfig.PACE_BACKUP)));
    }

    @Test void migrateDecidesPerFile() {
        var unset = new YamlConfiguration();
        unset.set("config_version", 2);
        assertTrue(InsomniaConfig.migrate(unset));
        assertEquals(2.5, unset.getDouble("fatigue.slowdown"), 1e-9, "unset rates are the defaults");

        var ownDebt = new YamlConfiguration();
        ownDebt.set("config_version", 2);
        ownDebt.set("fatigue.debt_per_minute", 0.2);
        assertTrue(InsomniaConfig.migrate(ownDebt));
        assertEquals(1.0, ownDebt.getDouble("fatigue.slowdown"), 1e-9);

        var explicit = new YamlConfiguration();
        explicit.set("config_version", 2);
        explicit.set("fatigue.slowdown", 3.0);
        assertTrue(InsomniaConfig.migrate(explicit));
        assertEquals(3.0, explicit.getDouble("fatigue.slowdown"), 1e-9, "a slowdown already set stays");

        var versionOne = new YamlConfiguration();
        versionOne.set("config_version", 1);
        versionOne.set("fatigue.base_per_minute", 0.5);
        versionOne.set("fatigue.debt_per_minute", 0.35);
        assertTrue(InsomniaConfig.migrate(versionOne));
        assertEquals(0.125, versionOne.getDouble("fatigue.base_per_minute"), 1e-9);
        assertEquals(2.5, versionOne.getDouble("fatigue.slowdown"), 1e-9, "the old defaults of version 1 count as defaults");
        assertFalse(InsomniaConfig.migrate(versionOne), "runs once");
    }

    @Test void theUpgradeLineSaysWhatHappened() {
        assertTrue(InsomniaConfig.paceUpgradeLine(2.5).contains("2.5 times slower"));
        assertTrue(InsomniaConfig.paceUpgradeLine(1.0).contains("stay as they are"));
        assertTrue(InsomniaConfig.paceUpgradeLine(1.0).contains(InsomniaConfig.PACE_BACKUP));
    }
}
