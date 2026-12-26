package at.vystorm.insomnia.config;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import at.vystorm.insomnia.service.SoundCues;
import java.io.InputStream;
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

/** sounds.* (0.33.0): vanilla defaults equal to the shipped file, own keys, the old pack yawn counts as unset. */
class SoundConfigTest {
    @TempDir Path folder;
    private JavaPlugin plugin;

    private static InputStream resource(String name) {
        return Objects.requireNonNull(SoundConfigTest.class.getClassLoader().getResourceAsStream(name), name);
    }

    @BeforeEach void setUp() throws Exception {
        for (String name : List.of("config.yml", "stimulants.yml", "mobs.yml"))
            Files.copy(resource(name), folder.resolve(name), StandardCopyOption.REPLACE_EXISTING);
        plugin = mock(JavaPlugin.class);
        when(plugin.getDataFolder()).thenReturn(folder.toFile());
        when(plugin.getResource("config.yml")).thenAnswer(ignored -> resource("config.yml"));
        when(plugin.getLogger()).thenReturn(java.util.logging.Logger.getAnonymousLogger());
    }

    private InsomniaConfig with(Object... pathValue) throws Exception {
        YamlConfiguration file = YamlConfiguration.loadConfiguration(folder.resolve("config.yml").toFile());
        for (int i = 0; i < pathValue.length; i += 2) file.set((String) pathValue[i], pathValue[i + 1]);
        file.save(folder.resolve("config.yml").toFile());
        return new InsomniaConfig(plugin, Vystorm.vystorm_core.config.YamlFilesInterface.DEFAULT);
    }

    @Test void theShippedFileHoldsExactlyTheCodeDefaults() throws Exception {
        InsomniaConfig config = with();
        for (var entry : SoundCues.DEFAULTS.entrySet()) assertEquals(entry.getValue(), config.cue(entry.getKey()), entry.getKey());
        assertEquals(SoundCues.WHISPERS, config.whisperSounds());
        assertNull(config.cue("nope"));
    }

    @Test void ownKeysVolumesAndSilence() throws Exception {
        InsomniaConfig config = with("sounds.yawn.key", "entity.horse.breathe", "sounds.yawn.volume", 5.0, "sounds.yawn.pitch", 0.1,
                "sounds.second_wind.key", "", "sounds.watcher_vanish.key", "Not A Key",
                "sounds.whispers", List.of("myserver:whisper.one", "bad key", "myserver:whisper.one"));
        assertEquals(new SoundCues.Cue("minecraft:entity.horse.breathe", 2.0f, 0.5f), config.cue("yawn"), "clamped");
        assertTrue(config.cue("second_wind").silent());
        assertEquals(SoundCues.DEFAULTS.get("watcher_vanish").key(), config.cue("watcher_vanish").key(), "invalid key: default");
        assertEquals(List.of("myserver:whisper.one"), config.whisperSounds());
        assertEquals(SoundCues.WHISPERS, with("sounds.whispers", List.of("bad key")).whisperSounds(), "nothing usable: the default pool");
    }

    @Test void theOldSilentPackYawnBecomesVanillaButAnOwnOneStays() throws Exception {
        assertEquals("minecraft:entity.fox.sleep", with("sounds.yawn", null, "hallucinations.custom_yawn_sound", "vystorm:insomnia.yawn").cue("yawn").key());
        assertEquals("myserver:yawn", with("sounds.yawn", null, "hallucinations.custom_yawn_sound", "myserver:yawn").cue("yawn").key());
        assertEquals("minecraft:entity.fox.sleep", with("sounds.yawn.key", "minecraft:entity.fox.sleep", "hallucinations.custom_yawn_sound", "myserver:yawn").cue("yawn").key(),
                "sounds.yawn wins");
    }
}
