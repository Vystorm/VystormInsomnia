package at.vystorm.insomnia.ui;

import Vystorm.vystorm_core.API;
import Vystorm.vystorm_core.compat.dialog.DialogBody;
import Vystorm.vystorm_core.compat.dialog.DialogButton;
import Vystorm.vystorm_core.compat.dialog.DialogRequest;
import Vystorm.vystorm_core.panel.PanelContext;
import Vystorm.vystorm_core.panel.Result;
import Vystorm.vystorm_core.panel.Ui;
import at.vystorm.insomnia.config.InsomniaConfig;
import at.vystorm.insomnia.dream.DreamService;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

public final class DreamMenu {
    private final Plugin plugin;
    private final API api;
    private final Messages texts;
    private final DreamService dreams;
    private final InsomniaConfig config;
    private final InsomniaMenu menu;

    public DreamMenu(Plugin plugin, API api, Messages texts, DreamService dreams, InsomniaConfig config, InsomniaMenu menu) {
        this.plugin = plugin;
        this.api = api;
        this.texts = texts;
        this.dreams = dreams;
        this.config = config;
        this.menu = menu;
    }

    boolean available(Player p) {
        return config.menuEnabled() && config.dreamEnabled() && p.hasPermission("insomnia.use") && p.hasPermission("insomnia.dream");
    }

    private record Action(String key, Consumer<Player> run) {}

    private List<Action> actions(Player p) {
        List<Action> result = new ArrayList<>();
        if (!dreams.questActions(p).isEmpty()) result.add(new Action("quest", this::quest));
        result.add(new Action("pouch", this::pouch));
        if (config.dreamWeeklyEnabled() && dreams.hasKeep()) result.add(new Action("weekly", this::weekly));
        if (config.dreamCompanionsEnabled()) result.add(new Action("companions", this::companions));
        return result;
    }

    Ui.Box panel(PanelContext ctx) {
        Player p = ctx.player();
        // 0.39.0: icon buttons with a gap, like the other Vystorm menus
        Ui.Box box = Ui.col().gap(6);
        for (Action action : actions(p)) box.child(Ui.button(action.key()).label(ctx.text("qol." + action.key()))
                .icon(Ui.item(icon(action.key())))
                .onClick(a -> { action.run().accept(p); return Result.ok(); }));
        return box;
    }

    static org.bukkit.Material icon(String action) {
        return switch (action) {
            case "quest" -> org.bukkit.Material.WRITABLE_BOOK;
            case "pouch" -> org.bukkit.Material.CHEST;
            case "weekly" -> org.bukkit.Material.CLOCK;
            case "companions" -> org.bukkit.Material.PLAYER_HEAD;
            default -> org.bukkit.Material.PAPER;
        };
    }

    void open(Player p) {
        if (!available(p)) return;
        List<DialogButton> buttons = new ArrayList<>();
        for (Action action : actions(p)) buttons.add(button(p, "qol." + action.key(), action.run()));
        buttons.add(button(p, "panel.tab-status", menu::show));
        show(p, "qol.realm", List.of(), buttons);
    }

    private void quest(Player p) {
        if (!available(p) || dreams.questActions(p).isEmpty()) return;
        List<DialogButton> buttons = new ArrayList<>();
        for (String action : dreams.questActions(p)) {
            if (!action.equals("status")) buttons.add(button(p, "commands.dream.values." + action, viewer -> {
                dreams.quest(viewer, action);
                if (action.equals("pause") || action.equals("start")) quest(viewer);
            }));
        }
        buttons.add(button(p, "qol.realm", this::open));
        show(p, "qol.quest", dreams.questLines(p), buttons);
    }

    private void pouch(Player p) { pouch(p, null); }

    private void pouch(Player p, String feedback) {
        if (!available(p)) return;
        List<DialogButton> buttons = new ArrayList<>();
        boolean inside = dreams.inDream(p.getUniqueId());
        if (!inside) buttons.add(button(p, "qol.claim", viewer -> {
            if (dreams.inDream(viewer.getUniqueId())) pouch(viewer);
            else pouch(viewer, DreamService.claimMessage(dreams.claim(viewer)));
        }));
        buttons.add(button(p, "qol.realm", this::open));
        List<String> lines = new ArrayList<>();
        if (feedback != null) lines.add(texts.plain(p, feedback));
        lines.add(texts.plain(p, "qol.pending", "count", dreams.pendingRewards(p)));
        if (inside) lines.add(texts.plain(p, "qol.outside"));
        show(p, "qol.pouch", lines, buttons);
    }

    private void weekly(Player p) {
        if (available(p) && config.dreamWeeklyEnabled())
            show(p, "qol.weekly", dreams.weeklyLines(p), List.of(button(p, "qol.realm", this::open)));
    }

    private void companions(Player p) {
        if (!available(p) || !config.dreamCompanionsEnabled()) return;
        List<DialogButton> buttons = new ArrayList<>();
        for (String name : dreams.companionNames(p, false))
            buttons.add(button(p, "qol.invite", viewer -> dreams.invite(viewer, name), "player", name));
        for (String name : dreams.companionNames(p, true))
            buttons.add(button(p, "qol.join", viewer -> dreams.join(viewer, name), "player", name));
        buttons.add(button(p, "commands.dream.sub.leave.name", viewer -> {
            if (config.dreamCompanionsEnabled()) dreams.leaveShared(viewer);
        }));
        buttons.add(button(p, "qol.realm", this::open));
        show(p, "qol.companions", dreams.sharedWith(p.getUniqueId()), buttons);
    }

    private DialogButton button(Player p, String key, Consumer<Player> run, Object... args) {
        return new DialogButton(texts.component(p, key, args), (viewer, response) -> {
            if (available(viewer)) run.accept(viewer);
        });
    }

    private void show(Player p, String key, List<String> lines, List<DialogButton> buttons) {
        var body = lines.stream().map(line -> (DialogBody) DialogBody.plainMessage(
                LegacyComponentSerializer.legacySection().deserialize(line), 300)).toList();
        api.dialogs().open(plugin, p, new DialogRequest(texts.component(p, key), body, List.of(), buttons,
                this::available, () -> {}, texts.text(p, "dialog.close"), 2));
    }
}
