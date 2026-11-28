package at.vystorm.insomnia.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyFloat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipFile;
import org.bukkit.Location;
import org.bukkit.SoundCategory;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * The hallucination sounds are Minecraft's own: every default key is a sound of Paper 1.20.6 AND of Paper 26.2 (read from
 * the {@code org/bukkit/Sound} class of both API jars, which name every vanilla sound by its key).
 */
class SoundCuesTest {
    private static final Pattern KEY = Pattern.compile("[a-z_]+\\.[a-z0-9_.]+");
    /** Paper 1.20.6 API, the same library tree the plugin's compat1206 task compiles against. */
    static final Path API_1206 = Path.of(System.getProperty("user.home"),
            "source/tools/smoke-1206/libraries/io/papermc/paper/paper-api/1.20.6-R0.1-SNAPSHOT/paper-api-1.20.6-R0.1-SNAPSHOT.jar");

    private static Set<String> keysIn(byte[] classFile) {
        Set<String> keys = new HashSet<>();
        Matcher m = KEY.matcher(new String(classFile, StandardCharsets.ISO_8859_1));
        while (m.find()) keys.add(m.group());
        return keys;
    }

    private static Set<String> keys262() throws Exception {
        try (InputStream in = org.bukkit.Sound.class.getClassLoader().getResourceAsStream("org/bukkit/Sound.class")) {
            assertNotNull(in);
            return keysIn(in.readAllBytes());
        }
    }

    private static Set<String> keys1206() throws Exception {
        Assumptions.assumeTrue(Files.isRegularFile(API_1206), "Paper 1.20.6 API jar not on this machine: " + API_1206);
        try (ZipFile zip = new ZipFile(API_1206.toFile()); InputStream in = zip.getInputStream(zip.getEntry("org/bukkit/Sound.class"))) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            in.transferTo(out);
            return keysIn(out.toByteArray());
        }
    }

    private static List<String> everyDefault() {
        List<String> all = new ArrayList<>(SoundCues.WHISPERS);
        for (SoundCues.Cue cue : SoundCues.DEFAULTS.values()) if (!cue.silent()) all.add(cue.key());
        for (List<String> alternatives : SoundCues.ALTERNATIVES.values()) all.addAll(alternatives);
        return all;
    }

    @Test void everyDefaultAndAlternativeIsAVanillaSoundOn1206And262() throws Exception {
        Set<String> modern = keys262();
        assertTrue(modern.contains("entity.warden.heartbeat") && modern.size() > 1000, "the key list was read: " + modern.size());
        for (String key : everyDefault()) {
            assertTrue(key.startsWith("minecraft:"), key);
            assertTrue(modern.contains(SoundCues.path(key)), "26.2: " + key);
        }
        Set<String> old = keys1206();
        assertTrue(old.size() > 1000);
        for (String key : everyDefault()) assertTrue(old.contains(SoundCues.path(key)), "1.20.6: " + key);
    }

    @Test void noDefaultSoundsLikeRealDanger() {
        List<String> danger = List.of("creeper", "zombie", "explode", "explosion", "warden", "ghast", "wither", "vex", "tnt",
                "skeleton", "spider", "lightning", "raid", "siren", "evoker", "ravager", "phantom", "hurt", "death");
        List<String> defaults = new ArrayList<>(SoundCues.WHISPERS);
        for (SoundCues.Cue cue : SoundCues.DEFAULTS.values()) defaults.add(cue.key());
        for (String key : defaults) for (String word : danger) assertFalse(key.contains(word), key + " sounds like " + word);
        for (SoundCues.Cue cue : SoundCues.DEFAULTS.values()) assertTrue(cue.volume() <= 0.6f, "quiet: " + cue);
    }

    @Test void keysAreCleanedWithAFallbackAndBlankIsSilent() {
        assertEquals("minecraft:ambient.cave", SoundCues.clean("ambient.cave", "x:y"));
        assertEquals("myserver:night.whisper", SoundCues.clean(" myserver:night.whisper ", "x:y"), "a pack key is kept");
        assertEquals("", SoundCues.clean("", "x:y"));
        assertEquals("", SoundCues.clean("   ", "x:y"));
        assertEquals("x:y", SoundCues.clean(null, "x:y"));
        assertEquals("x:y", SoundCues.clean("Ambient Cave", "x:y"));
        assertEquals("x:y", SoundCues.clean("a:b:c", "x:y"));
        assertTrue(new SoundCues.Cue("", 1, 1).silent());
    }

    @Test void whispersNeverRepeat() {
        String last = null;
        for (int i = 0; i < 400; i++) {
            String next = SoundCues.pick(SoundCues.WHISPERS, last, (i * 0.37) % 1.0);
            assertNotNull(next);
            assertNotEquals(last, next);
            last = next;
        }
        Set<String> seen = new HashSet<>();
        for (double roll = 0; roll < 1; roll += 0.05) seen.add(SoundCues.pick(SoundCues.WHISPERS, null, roll));
        assertEquals(new HashSet<>(SoundCues.WHISPERS), seen, "every whisper can come");
        assertEquals("a:b", SoundCues.pick(List.of("a:b"), "a:b", 0.5), "a pool of one may repeat");
        assertNull(SoundCues.pick(List.of(), null, 0.5));
    }

    @Test void playNeverThrowsAndFallsBackOnce() {
        Player player = mock(Player.class);
        Location at = new Location(null, 0, 64, 0);
        doThrow(new IllegalArgumentException("unknown")).when(player).playSound(any(Location.class), eq("bad:key"), any(SoundCategory.class), anyFloat(), anyFloat());
        SoundCues.play(player, at, new SoundCues.Cue("bad:key", 0.5f, 1f), SoundCategory.VOICE, "minecraft:ambient.cave");
        verify(player).playSound(at, "minecraft:ambient.cave", SoundCategory.VOICE, 0.5f, 1f);
        doThrow(new IllegalArgumentException("unknown")).when(player).playSound(any(Location.class), eq("minecraft:ambient.cave"), any(SoundCategory.class), anyFloat(), anyFloat());
        assertDoesNotThrow(() -> SoundCues.play(player, at, new SoundCues.Cue("bad:key", 0.5f, 1f), SoundCategory.VOICE, "minecraft:ambient.cave"));
        SoundCues.play(player, at, new SoundCues.Cue("", 0.5f, 1f), SoundCategory.VOICE, "minecraft:ambient.cave");
        SoundCues.play(player, at, null, SoundCategory.VOICE, "minecraft:ambient.cave");
        verify(player, times(4)).playSound(any(Location.class), any(String.class), any(SoundCategory.class), anyFloat(), anyFloat());
    }
}
