package at.vystorm.insomnia.service;

import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.entity.Player;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

/**
 * Short sleep lines ("Full recovery in 60s", "deep sleep", "fully rested", "you wake up") go to the action bar
 * instead of chat when {@code sleep.messages} is {@code action_bar} (default since 0.37.0), or nowhere with
 * {@code off}. After a note the speed line of the time acceleration waits {@link #HOLD_MILLIS}, so the note can be
 * read. Action bar lines go out a few ticks later ({@code soon}): vanilla's own "1/2 players sleeping" line comes
 * right after the bed is entered and would replace them at once. Server thread only.
 */
public final class SleepNotes {
    public enum Mode { CHAT, ACTION_BAR, OFF;
        public static Mode parse(String value) {
            if (value == null) return ACTION_BAR;
            return switch (value.trim().toLowerCase(Locale.ROOT).replace('-', '_')) {
                case "chat" -> CHAT;
                case "off", "none", "false" -> OFF;
                default -> ACTION_BAR;
            };
        }
    }

    public static final long HOLD_MILLIS = 3_000L;

    private final Supplier<Mode> mode;
    private final BiConsumer<Player, String> actionBar;
    private final Map<UUID, Long> heldUntil = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.function.Consumer<Runnable> soon;

    public SleepNotes(Supplier<Mode> mode, BiConsumer<Player, String> actionBar) { this(mode, actionBar, Runnable::run); }

    /** {@code soon} runs the action bar line a few ticks later (scheduler); tests pass {@code Runnable::run}. */
    public SleepNotes(Supplier<Mode> mode, BiConsumer<Player, String> actionBar, java.util.function.Consumer<Runnable> soon) {
        this.mode = mode;
        this.actionBar = actionBar;
        this.soon = soon;
    }

    /** Action bar through Core's platform layer (legacy {@code §} text). */
    public static BiConsumer<Player, String> coreActionBar(Vystorm.vystorm_core.API api) {
        return (player, text) -> api.compat().platform().sendActionBar(player, LegacyComponentSerializer.legacySection().deserialize(text));
    }

    /** Sends one short sleep line the way the server chose: {@code chatLine} with prefix, {@code barLine} without. */
    public void send(Player player, String chatLine, String barLine) {
        if (player == null || chatLine == null) return;
        switch (mode.get()) {
            case OFF -> { }
            case CHAT -> player.sendMessage(chatLine);
            case ACTION_BAR -> {
                heldUntil.put(player.getUniqueId(), System.currentTimeMillis() + HOLD_MILLIS);
                soon.accept(() -> {
                    if (!player.isOnline()) return;
                    try {
                        actionBar.accept(player, barLine == null ? chatLine : barLine);
                        heldUntil.put(player.getUniqueId(), System.currentTimeMillis() + HOLD_MILLIS);
                    } catch (RuntimeException | LinkageError noActionBar) {
                        player.sendMessage(chatLine);
                    }
                });
            }
        }
    }

    /** True while a note sent to this player should stay readable. */
    public boolean holding(UUID player, long now) {
        Long until = heldUntil.get(player);
        if (until == null) return false;
        if (now < until) return true;
        heldUntil.remove(player);
        return false;
    }

    public void forget(UUID player) { heldUntil.remove(player); }
}
