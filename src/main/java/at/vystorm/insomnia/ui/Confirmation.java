package at.vystorm.insomnia.ui;

import Vystorm.vystorm_core.API;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.function.Consumer;
import java.util.function.Predicate;

public final class Confirmation {
    private Confirmation() {}

    public static void open(Plugin plugin, API api, Messages texts, Player viewer, String description,
                            Predicate<Player> allowed, Consumer<Player> confirm, Consumer<Player> cancel) {
        api.dialogs().confirm(plugin, viewer, texts.ref("qol.confirm"), description,
                () -> { if (allowed.test(viewer)) confirm.accept(viewer); },
                () -> cancel.accept(viewer), allowed);
    }
}
