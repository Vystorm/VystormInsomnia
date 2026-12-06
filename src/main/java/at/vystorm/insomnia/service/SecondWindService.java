package at.vystorm.insomnia.service;

import at.vystorm.insomnia.api.InsomniaStage;
import at.vystorm.insomnia.config.InsomniaConfig;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.SoundCategory;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Second wind (0.33.0): the first time a player reaches Overtired (60+) in an awake cycle, a heartbeat and three
 * minutes of Speed I and Haste I; when it ends, fatigue rises by five points. Once per awake cycle ({@link AwakeCycle},
 * kept in the player's data, so leaving and joining does not give a second one). Switch {@code rewards.second_wind.enabled}.
 */
public final class SecondWindService {
    public static final int DURATION_TICKS = 3_600;
    public static final long DURATION_MILLIS = DURATION_TICKS * 50L;
    public static final double COST = 5.0;

    private final InsomniaConfig config;
    private final FatigueService fatigue;
    private final Predicate<UUID> away;

    /** @param away players in the Dream Realm, napping or nodding off: no Second wind for them right now */
    public SecondWindService(InsomniaConfig config, FatigueService fatigue, Predicate<UUID> away) {
        this.config = config;
        this.fatigue = fatigue;
        this.away = away;
    }

    /** Busy, in combat or just joined: the Second wind waits a moment (0.33.0 calm rules, without the budget window). */
    private Predicate<UUID> notNow = id -> false;

    public void waitWhile(Predicate<UUID> notNow) { this.notNow = notNow; }

    /** Overtired is the third stage threshold (60 by default). */
    static boolean reached(double fatigueValue, List<Double> thresholds) {
        return thresholds.size() >= 3 && fatigueValue >= thresholds.get(2);
    }

    /** True when the Second wind is due now for this player (pure decision, used by {@link #tick}). */
    static boolean due(boolean enabled, boolean used, double fatigueValue, List<Double> thresholds, boolean eligible) {
        return enabled && !used && eligible && reached(fatigueValue, thresholds);
    }

    public void tick(long now) {
        List<Double> thresholds = config.stageThresholds();
        if (thresholds.isEmpty()) return;
        for (Player player : Bukkit.getOnlinePlayers()) {
            UUID id = player.getUniqueId();
            if (!fatigue.ready(id) || fatigue.state(id).isEmpty()) continue;
            PersistentDataContainer pdc = player.getPersistentDataContainer();
            double value = fatigue.fatigue(id);
            AwakeCycle.update(pdc, value, thresholds.get(0));
            long dueAt = AwakeCycle.secondWindDue(pdc);
            if (dueAt > 0 && now >= dueAt) {
                AwakeCycle.clearSecondWindDue(pdc);
                fatigue.addFatigue(id, COST);
                player.sendMessage(config.message(player, "second_wind.end", "fatigue", (int) COST));
                continue;
            }
            boolean eligible = !player.isDead() && !player.isSleeping() && !fatigue.isSleeping(id) && !away.test(id) && !notNow.test(id)
                    && (player.getGameMode() == GameMode.SURVIVAL || player.getGameMode() == GameMode.ADVENTURE);
            if (due(config.secondWindEnabled(), AwakeCycle.secondWindUsed(pdc), value, thresholds, eligible)) {
                AwakeCycle.markSecondWind(pdc, now + DURATION_MILLIS);
                boost(player);
                fatigue.markHistory(id, now, HallucinationService.marker("second_wind", fatigue.stage(id), value, fatigue.sleepDebt(id)));
            }
        }
    }

    /** Sound and description for the admin preview ({@code /insomnia admin effect <player> second_wind}). */
    public void preview(Player player, long now) {
        cue(player);
        player.sendMessage(config.message(player, "wind_preview", "minutes", DURATION_TICKS / 1200, "fatigue", (int) COST));
    }

    /** Speed I and Haste I; replaced in unit tests (potion types need the server registry). */
    java.util.function.Consumer<Player> potions = player -> {
        player.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, DURATION_TICKS, 0, false, false, true));
        player.addPotionEffect(new PotionEffect(PotionEffectType.HASTE, DURATION_TICKS, 0, false, false, true));
    };

    private void boost(Player player) {
        potions.accept(player);
        cue(player);
        player.sendMessage(config.message(player, "second_wind.start", "minutes", DURATION_TICKS / 1200, "fatigue", (int) COST));
    }

    private void cue(Player player) {
        SoundCues.play(config.volumeFor(player), player, player.getLocation(), config.cue("second_wind"), SoundCategory.PLAYERS, SoundCues.DEFAULTS.get("second_wind").key());
    }
}
