package at.vystorm.insomnia;

import at.vystorm.insomnia.api.InsomniaStage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.bukkit.GameMode;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

final class LiteMode implements VystormInsomniaPlugin.Mode, Listener {
    static final String NOTICE = "Running in Lite mode. Install Vystorm Core for menus, settings and more: "
            + "https://www.spigotmc.org/resources/vystorm-core.139848/";
    private static final List<Double> STAGES = List.of(20.0, 40.0, 60.0, 80.0);

    private final JavaPlugin plugin;
    private final File file;
    private final YamlConfiguration fatigue = new YamlConfiguration();
    private BukkitTask timer;
    private int secondsSinceSave;
    private boolean dirty;
    private CompletableFuture<Boolean> pendingSave;

    LiteMode(JavaPlugin plugin) {
        this.plugin = plugin;
        file = new File(plugin.getDataFolder(), "lite-fatigue.yml");
    }

    @Override public void onEnable() {
        if (file.exists()) {
            try {
                fatigue.load(file);
            } catch (IOException | InvalidConfigurationException ex) {
                plugin.getLogger().severe("Could not load " + file.getName() + ": " + ex.getMessage());
                plugin.getServer().getPluginManager().disablePlugin(plugin);
                return;
            }
        }
        plugin.getLogger().info(NOTICE);
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        timer = plugin.getServer().getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L);
    }

    static double fatigueAfter(double fatigue, boolean asleep, int seconds) {
        return Math.clamp(fatigue + seconds * (asleep ? -1.0 : 0.05 / 60), 0, 100);
    }

    private void tick() {
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            GameMode mode = player.getGameMode();
            if (mode == GameMode.CREATIVE || mode == GameMode.SPECTATOR || player.isDead()) continue;
            String id = player.getUniqueId().toString();
            double previous = fatigue.getDouble(id);
            double next = fatigueAfter(previous, player.isSleeping(), 1);
            if (previous == next) continue;
            fatigue.set(id, next == 0 ? null : next);
            dirty = true;
            InsomniaStage stage = InsomniaStage.fromFatigue(next, STAGES);
            if (stage != InsomniaStage.fromFatigue(previous, STAGES) && (next > previous || stage == InsomniaStage.RESTED)) {
                player.sendMessage(switch (stage) {
                    case RESTED -> "You feel rested.";
                    case TIRED -> "You feel tired.";
                    case EXHAUSTED -> "You feel exhausted.";
                    case OVERMUEDET -> "You feel overtired.";
                    case SLEEP_DEPRIVATION -> "You are sleep deprived.";
                });
            }
        }
        if (++secondsSinceSave >= 300) {
            secondsSinceSave = 0;
            save();
        }
    }

    @EventHandler public void join(PlayerJoinEvent event) {
        if (event.getPlayer().isOp()) event.getPlayer().sendMessage(NOTICE);
    }

    @EventHandler public void quit(PlayerQuitEvent event) {
        save();
    }

    @Override public void onDisable() {
        if (timer != null) timer.cancel();
        finishPendingSave();
        if (dirty) writeSnapshot(fatigue.saveToString());
    }

    private void save() {
        if (pendingSave != null && !pendingSave.isDone()) return;
        finishPendingSave();
        if (!dirty) return;
        String snapshot = fatigue.saveToString();
        pendingSave = CompletableFuture.supplyAsync(() -> writeSnapshot(snapshot));
        dirty = false;
    }

    private void finishPendingSave() {
        if (pendingSave == null) return;
        if (!pendingSave.join()) dirty = true;
        pendingSave = null;
    }

    private boolean writeSnapshot(String snapshot) {
        File pending = new File(file.getParentFile(), file.getName() + ".tmp");
        try {
            Files.createDirectories(file.getParentFile().toPath());
            Files.writeString(pending.toPath(), snapshot);
            Files.move(pending.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException ex) {
            plugin.getLogger().severe("Could not save " + file.getName() + ": " + ex.getMessage());
            return false;
        }
    }
}
