package at.vystorm.insomnia.service;

import at.vystorm.insomnia.api.InsomniaStage;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Every hallucination the plugin can show (0.33.0). Each one has its own switch {@code hallucinations.effects.<id>}
 * and weight {@code hallucinations.weights.<id>}; {@link #defaultOn} is what a fresh config ships with.
 * <p>
 * {@code soft}: allowed as the first effect after a stage change, so every stage starts gently. {@code visual}: changes
 * what the player sees; skipped for players who chose "calm visuals" in {@code /vsettings}. {@code legacy}: an effect
 * of 0.32.0 and older, kept behind its switch for one more version.
 */
public enum Effect {
    YAWN("yawn", InsomniaStage.TIRED, 24, true, true, false, false),
    HEAVY_EYELIDS("heavy_eyelids", InsomniaStage.TIRED, 20, true, true, true, false),
    WHISPERS("whispers", InsomniaStage.EXHAUSTED, 18, true, true, false, false),
    AFTERIMAGE("afterimage", InsomniaStage.EXHAUSTED, 14, true, false, true, false),
    WATCHER("watcher", InsomniaStage.EXHAUSTED, 6, true, false, true, false),
    /** In the pool only at Overtired (warning and a one-second blink); at 80+ the microsleep service runs it. */
    NODDING_OFF("nodding_off", InsomniaStage.OVERMUEDET, 10, true, false, false, false),
    DOOR("door", InsomniaStage.EXHAUSTED, 10, true, true, false, true),
    SHADOW("shadow", InsomniaStage.EXHAUSTED, 10, true, false, true, true),
    FOOTSTEPS("footsteps", InsomniaStage.EXHAUSTED, 18, false, false, false, true),
    CREEPER("creeper", InsomniaStage.EXHAUSTED, 12, false, false, false, true),
    DARKNESS("darkness", InsomniaStage.EXHAUSTED, 12, false, false, true, true),
    BLINDNESS("blindness", InsomniaStage.EXHAUSTED, 8, false, false, true, true),
    SIGHT_LOSS("sight_loss", InsomniaStage.EXHAUSTED, 6, false, false, true, true);

    private final String id;
    private final InsomniaStage minStage;
    private final int defaultWeight;
    private final boolean defaultOn;
    private final boolean soft;
    private final boolean visual;
    private final boolean legacy;

    Effect(String id, InsomniaStage minStage, int defaultWeight, boolean defaultOn, boolean soft, boolean visual, boolean legacy) {
        this.id = id;
        this.minStage = minStage;
        this.defaultWeight = defaultWeight;
        this.defaultOn = defaultOn;
        this.soft = soft;
        this.visual = visual;
        this.legacy = legacy;
    }

    public String id() { return id; }
    public InsomniaStage minStage() { return minStage; }
    public int defaultWeight() { return defaultWeight; }
    public boolean defaultOn() { return defaultOn; }
    public boolean soft() { return soft; }
    public boolean visual() { return visual; }
    public boolean legacy() { return legacy; }

    /** The hard effects of 0.32.0 that 0.33.0 switches off by default. */
    public static final List<Effect> HARD = Arrays.stream(values()).filter(e -> !e.defaultOn).toList();

    public static List<String> ids() { return Arrays.stream(values()).map(Effect::id).toList(); }

    public static Optional<Effect> of(String id) {
        if (id == null) return Optional.empty();
        String normal = id.toLowerCase(Locale.ROOT);
        return Arrays.stream(values()).filter(e -> e.id.equals(normal)).findFirst();
    }
}
