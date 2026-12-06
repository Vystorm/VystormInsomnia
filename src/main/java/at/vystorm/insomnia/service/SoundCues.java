package at.vystorm.insomnia.service;

import org.bukkit.Location;
import org.bukkit.SoundCategory;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * The sounds of the hallucinations (0.33.0): Minecraft's own sounds by key, so nothing needs a resource pack. Every
 * default key exists on Paper 1.20.6 and 26.x (checked by {@code SoundCuesTest} against both API jars). A server may
 * set any key, also one of its own pack; a key that is not a valid sound id falls back to the default, and '' is
 * silent. Nothing here sounds like real danger (no creeper, no zombie, no explosion, no Warden).
 */
public final class SoundCues {
    private SoundCues() {}

    /** One sound: key ('' = silent), volume and pitch. */
    public record Cue(String key, float volume, float pitch) {
        public boolean silent() { return key.isEmpty(); }
    }

    /** Defaults per cue id ({@code sounds.<id>.key|volume|pitch} in config.yml). */
    public static final Map<String, Cue> DEFAULTS = Map.of(
            // a sleepy breath, low and quiet: reads as a yawn
            "yawn", new Cue("minecraft:entity.fox.sleep", 0.6f, 0.7f),
            // a soft rising chime, no heartbeat: the Warden's heartbeat would read as a Warden nearby
            "second_wind", new Cue("minecraft:block.beacon.power_select", 0.5f, 1.4f),
            // the Watcher appears in silence; when it vanishes, a faint soul sigh
            "watcher_appear", new Cue("", 0.3f, 0.6f),
            "watcher_vanish", new Cue("minecraft:particle.soul_escape", 0.35f, 0.5f),
            // an afterimage fades with a faint glassy shimmer
            "afterimage_vanish", new Cue("minecraft:block.amethyst_block.chime", 0.2f, 0.6f),
            "nodding_off_averted", new Cue("", 0.4f, 1.0f));

    /** Alternatives the owner can set, also on 1.20.6 and 26.x. */
    public static final Map<String, List<String>> ALTERNATIVES = Map.of(
            "yawn", List.of("minecraft:entity.horse.breathe", "minecraft:entity.sniffer.sniffing"),
            "second_wind", List.of("minecraft:entity.warden.heartbeat", "minecraft:block.amethyst_block.resonate"));

    /** Whispers: quiet, odd-pitched, picked at random without repeating. */
    public static final List<String> WHISPERS = List.of("minecraft:particle.soul_escape",
            "minecraft:ambient.soul_sand_valley.additions", "minecraft:ambient.cave", "minecraft:ambient.warped_forest.additions");

    /** Whispers play as VOICE, so stopping them never stops real cave ambience or music. */
    public static final SoundCategory WHISPER_CATEGORY = SoundCategory.VOICE;

    private static final Pattern KEY = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");

    /**
     * A usable sound key: blank = '' (silent), no namespace = {@code minecraft:}, anything that is not a valid sound id
     * (upper case, spaces, two colons) = {@code fallback}.
     */
    public static String clean(String raw, String fallback) {
        if (raw == null) return fallback;
        String key = raw.trim();
        if (key.isEmpty()) return "";
        if (key.indexOf(':') < 0) key = "minecraft:" + key;
        return KEY.matcher(key).matches() ? key : fallback;
    }

    /** Next whisper: never the one before (null when the pool is empty). */
    public static String pick(List<String> pool, String last, double roll) {
        List<String> candidates = pool.stream().filter(k -> !k.equals(last)).toList();
        if (candidates.isEmpty()) candidates = pool;
        if (candidates.isEmpty()) return null;
        int index = Math.max(0, Math.min(candidates.size() - 1, (int) (roll * candidates.size())));
        return candidates.get(index);
    }

    /** Plays the cue for this player only; never throws (a key the server refuses falls back, then stays silent). */
    public static void play(float scale, Player player, Location at, Cue cue, SoundCategory category, String fallbackKey) {
        if (scale > 0 && cue != null) play(player, at, new Cue(cue.key(), cue.volume() * scale, cue.pitch()), category, fallbackKey);
    }

    public static void play(Player player, Location at, Cue cue, SoundCategory category, String fallbackKey) {
        if (cue == null || cue.silent()) return;
        try {
            player.playSound(at, cue.key(), category, cue.volume(), cue.pitch());
        } catch (RuntimeException refused) {
            if (fallbackKey == null || fallbackKey.isEmpty() || fallbackKey.equals(cue.key())) return;
            try { player.playSound(at, fallbackKey, category, cue.volume(), cue.pitch()); }
            catch (RuntimeException ignored) { /* silent */ }
        }
    }

    /** The key without its namespace, as the Bukkit Sound constants of 1.20.6 and 26.x name it. */
    static String path(String key) {
        int colon = key.indexOf(':');
        return (colon < 0 ? key : key.substring(colon + 1)).toLowerCase(Locale.ROOT);
    }
}
