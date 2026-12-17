package at.vystorm.insomnia.service;

import at.vystorm.insomnia.InsomniaFlags.Key;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.UUID;

/** The warnings before a microsleep: the steps, their effects and the action bar. Server thread (Folia: the player's region thread). */
final class MicrosleepWarnings {
    private final MicrosleepService m;

    MicrosleepWarnings(MicrosleepService m) { this.m = m; }

    /**
     * Nodding off: "Your eyes are heavy... move or you will nod off" in the action bar and a yawn. Moving within
     * {@link #WARNING_MILLIS} shakes it off; staying idle ends in a one-second darkness blink ({@code blinkOnly},
     * Overtired; skipped for calm visuals) or in the short microsleep (Sleep deprivation). False when the player is
     * already nodding off or asleep.
     */
    public boolean warn(Player player, long now, boolean blinkOnly) {
        UUID uuid = player.getUniqueId();
        if (m.active.containsKey(uuid) || m.warnings.containsKey(uuid) || m.sleep.isSleeping(uuid) || player.isDead()) return false;
        if (m.config.denied(Key.MICROSLEEP, player) || m.config.denied(Key.HALLUCINATIONS, player)) return false;
        long input = m.activity == null ? 0L : m.activity.lastInputAt(uuid);
        m.warnings.put(uuid, new MicrosleepService.Warning(now, now + MicrosleepService.WARNING_MILLIS, blinkOnly, input));
        actionBar(player, "nodding_off.warning");
        SoundCues.play(m.config.volumeFor(player), player, player.getLocation(), m.config.cue("yawn"), org.bukkit.SoundCategory.PLAYERS, SoundCues.DEFAULTS.get("yawn").key());
        return true;
    }

    static MicrosleepService.WarningStep step(MicrosleepService.Warning warning, long now, long lastInputAt, boolean busy) {
        if (lastInputAt > warning.inputAt() || busy) return MicrosleepService.WarningStep.AVERTED;
        return now >= warning.deadline() ? MicrosleepService.WarningStep.DUE : MicrosleepService.WarningStep.WAIT;
    }

    void tickWarnings(long now) {
        if (m.warnings.isEmpty()) return;
        for (UUID uuid : m.warnings.keySet().toArray(UUID[]::new)) {
            MicrosleepService.Warning warning = m.warnings.get(uuid);
            Player player = Bukkit.getPlayer(uuid);
            if (player == null || !player.isOnline() || player.isDead() || m.sleep.isSleeping(uuid) || m.away.test(uuid)) { m.warnings.remove(uuid); continue; }
            long input = m.activity == null ? warning.inputAt() : m.activity.lastInputAt(uuid);
            boolean busy = m.budget != null && m.budget.busyNow(uuid, now);
            MicrosleepService.WarningStep step = step(warning, now, input, busy);
            if (step == MicrosleepService.WarningStep.WAIT) continue;
            m.warnings.remove(uuid);
            if (m.config.denied(Key.MICROSLEEP, player) || m.config.denied(Key.HALLUCINATIONS, player)) continue;
            if (step == MicrosleepService.WarningStep.AVERTED) {
                actionBar(player, "nodding_off.averted");
                SoundCues.play(m.config.volumeFor(player), player, player.getLocation(), m.config.cue("nodding_off_averted"), org.bukkit.SoundCategory.PLAYERS, null);
                if (m.fatigue.ready(uuid) && m.fatigue.state(uuid).isPresent())
                    m.fatigue.markHistory(uuid, now, HallucinationService.marker("nodding_off_averted", m.fatigue.stage(uuid), m.fatigue.fatigue(uuid), m.fatigue.sleepDebt(uuid)));
            } else if (warning.blinkOnly()) {
                if (!m.calmVisuals.test(player)) m.blink.accept(player);
            } else if (m.activity == null || !m.activity.inCombat(uuid, now)) {
                m.start(player, now);
            }
        }
    }

    private void actionBar(Player player, String key) {
        var texts = m.config.messages();
        if (texts == null) return;
        try { m.core.api().compat().platform().sendActionBar(player, texts.component(player, key)); }
        catch (RuntimeException | LinkageError failure) { player.sendMessage(m.config.message(player, key)); }
    }
}
