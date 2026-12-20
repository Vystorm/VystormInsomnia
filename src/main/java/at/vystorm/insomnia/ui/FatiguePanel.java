package at.vystorm.insomnia.ui;

import Vystorm.vystorm_core.API;
import Vystorm.vystorm_core._uiMethods.menu.MenuCategory;
import Vystorm.vystorm_core.panel.Panel;
import Vystorm.vystorm_core.panel.PanelContext;
import Vystorm.vystorm_core.panel.PanelSpec;
import Vystorm.vystorm_core.panel.Panels;
import Vystorm.vystorm_core.panel.Result;
import Vystorm.vystorm_core.panel.Ui;
import at.vystorm.insomnia.api.InsomniaStage;
import at.vystorm.insomnia.model.PlayerFatigueState;
import at.vystorm.insomnia.service.FatigueService;
import at.vystorm.insomnia.service.PlayerInsightHistory;
import at.vystorm.insomnia.service.RestedBonusService;
import at.vystorm.insomnia.service.SleepService;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * The fatigue status as a native client-mod panel (Core {@code Panels}, name {@code fatigue}, also the {@code /vmenu}
 * entry "Müdigkeit" in Charakter). Players without the mod get the existing dialog ({@link InsomniaMenu#open}) as
 * fallback. Server thread.
 */
public final class FatiguePanel {
    public static final String NAME = "fatigue";

    /** What the panel shows, computed from the player state (testable without a server). */
    public record View(InsomniaStage stage, double fatigue, double debt, long restedMinutes, long stimulantMinutes, boolean sleeping) {
        public static View of(PlayerFatigueState state, long restedMinutes, boolean sleeping, long now) {
            long stimulant = state.stimulantUntilEpochMillis() > now
                    ? Math.max(1L, (state.stimulantUntilEpochMillis() - now + 59_999L) / 60_000L) : 0L;
            return new View(state.insomniaStage(), state.fatigue(), state.sleepDebt(), restedMinutes, stimulant, sleeping);
        }
    }

    private final Plugin plugin;
    private final API api;
    private final Messages texts;
    private final FatigueService fatigue;
    private final SleepService sleep;
    private final RestedBonusService rested;
    private final Panels panels;
    private InsomniaMenu menu;
    void menu(InsomniaMenu menu) { this.menu = menu; }

    public FatiguePanel(Plugin plugin, API api, Messages texts, FatigueService fatigue, SleepService sleep, RestedBonusService rested) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.api = Objects.requireNonNull(api, "api");
        this.texts = Objects.requireNonNull(texts, "texts");
        this.fatigue = Objects.requireNonNull(fatigue, "fatigue");
        this.sleep = Objects.requireNonNull(sleep, "sleep");
        this.rested = Objects.requireNonNull(rested, "rested");
        this.panels = api.gui().panels().of(plugin);
    }

    /** Registers the panel with its {@code /vmenu} entry; {@code fallback} is the dialog for players without the mod. */
    public void register(java.util.function.Consumer<Player> fallback) { register(fallback, false); }

    /** @param web also offer the web page {@link InsomniaWeb#MODULE} ("Open web page" button) */
    public void register(java.util.function.Consumer<Player> fallback, boolean web) {
        PanelSpec.Builder builder = PanelSpec.builder(texts.ref("menu.title"));
        if (web) builder.web(InsomniaWeb.MODULE, "");
        panels.register(NAME, builder
                .access(p -> enabled.getAsBoolean() && p.hasPermission("insomnia.use"))
                .menu(MenuCategory.CHARACTER, Material.RED_BED, texts.ref("menu.description"))
                .dialogFallback(true)
                .fallback(fallback)
                .render(this::render)
                .build());
    }

    public void open(Player player) { panels.open(player, NAME); }

    private java.util.function.BooleanSupplier enabled = () -> true;

    /** {@code menu.enabled} (0.31.0): while it is false the panel and its menu entry are not offered. */
    public void enabledWhen(java.util.function.BooleanSupplier enabled) { this.enabled = Objects.requireNonNull(enabled, "enabled"); }

    Panel render(PanelContext ctx) {
        Player player = ctx.player();
        PlayerFatigueState state = fatigue.state(player.getUniqueId()).orElse(null);
        Panel page = Panel.page(ctx.text("dialog.title")).size(Panel.Size.SMALL).icon(Ui.item(Material.RED_BED));
        if (state == null) return page.children(Ui.text(ctx.text("panel.loading")).style(Ui.TextStyle.MUTED));
        long now = System.currentTimeMillis();
        View view = View.of(state, rested.remainingMinutes(player.getUniqueId(), now), sleep.isSleeping(player.getUniqueId()), now);
        Ui.Box status = Ui.col().gap(6).children(elements(view, ctx, texts.stageName(player, view.stage()), texts.hint(player, view.stage()),
                texts.restedLeft(player, view.restedMinutes())).toArray(Ui.Element<?>[]::new));
        List<PlayerInsightHistory.Entry> recent = fatigue.recentHistory(player.getUniqueId());
        if (menu != null) {
            var plain = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText();
            menu.contextLines(player).forEach(line -> status.child(Ui.text(plain.serialize(line))));
        }
        var tabs = tabs(ctx, status, historyLines(texts, player, recent, false, now), historyLines(texts, player, recent, true, now));
        if (menu != null && menu.dreams() != null && menu.dreams().available(player))
            tabs.tab("dream", ctx.text("panel.tab-dreams"), menu.dreams().panel(ctx));
        // 0.39.0: the hub tab opens Core's menu at once instead of a page with a single button
        tabs.lazyTab("home", ctx.text("panel.tab-hub")).onTab((a, tab) -> {
            if ("home".equals(tab)) a.closeAndThen(p -> api.gui().openDirectory(p, 0));
            return Result.ok();
        });
        page.size(Panel.Size.LARGE).children(tabs);
        List<Ui.Button> buttons = new ArrayList<>(List.of(footer(ctx,
                player.hasPermission(InsomniaMenu.ADMIN) ? InsomniaMenu.settingsKey(plugin) : null)));
        if (menu != null && menu.hasOverview(player)) buttons.add(Ui.button("overview").label(ctx.text("overview.button"))
                .onClick(a -> { menu.openOverview(player); return Result.ok(); }));
        return page.footer(buttons.toArray(Ui.Button[]::new));
    }

    /** Footer: refresh; for admins Core's settings panel on the Insomnia section ({@code Button.openSettings}, 0.26.4). */
    static Ui.Button[] footer(PanelContext ctx, String settingsKey) {
        List<Ui.Button> footer = new ArrayList<>();
        footer.add(Ui.button("refresh").label(ctx.text("dialog.refresh")).onClick(a -> { a.refresh(); return Result.ok(); }));
        if (settingsKey != null) footer.add(Ui.button("settings").label(ctx.text("panel.settings")).ghost().openSettings(settingsKey));
        return footer.toArray(Ui.Button[]::new);
    }

    /**
     * The panel body as tabs (0.33.0): Status (the elements below), History and Hallucinations, the same entries as
     * {@code /insomnia history} and {@code /insomnia triggers}, newest first; {@code history}/{@code triggers} are
     * the lines of {@link #historyLines}.
     */
    static Ui.Tabs tabs(PanelContext ctx, Ui.Element<?> status, List<String> history, List<String> triggers) {
        return Ui.tabs("views").tab("status", ctx.text("panel.tab-status"), status)
                .tab("history", ctx.text("panel.tab-history"), list(ctx, "history-list", history, "history.empty"))
                .tab("triggers", ctx.text("panel.tab-visions"), list(ctx, "triggers-list", triggers, "history.no_triggers"));
    }

    private static Ui.Box list(PanelContext ctx, String id, List<String> lines, String emptyKey) {
        Ui.Box box = Ui.col().gap(2).id(id);
        if (lines.isEmpty()) box.child(Ui.text(ctx.text(emptyKey)).id(id + "-empty").style(Ui.TextStyle.MUTED));
        for (String line : lines) box.child(Ui.text(line));
        return box.child(Ui.text(ctx.text("history.memory_only")).style(Ui.TextStyle.MUTED));
    }

    /**
     * The entries of {@code /insomnia history} ({@code triggers} false) or {@code /insomnia triggers} (only
     * hallucinations), newest first, as plain lines in the viewer's language, with the time as minutes ago. Used by
     * the panel and by the dialog fallback.
     */
    public static List<String> historyLines(Messages texts, Player viewer, List<PlayerInsightHistory.Entry> recent, boolean triggers, long now) {
        List<String> out = new ArrayList<>();
        for (PlayerInsightHistory.Entry entry : recent.reversed()) {
            String marker = entry.marker();
            if (triggers && !marker.startsWith("hallucination:")) continue;
            out.add(texts.plain(viewer, "panel.history-entry", "minutes", Math.max(0L, (now - entry.atMillis()) / 60_000L),
                    "fatigue", fmt(entry.fatigue()), "debt", fmt(entry.debt()), "event", event(texts, viewer, marker)));
        }
        return out;
    }

    /** The event text of one history marker, as {@code /insomnia history} names it. */
    static String event(Messages texts, Player viewer, String marker) {
        if (marker.startsWith("admin:")) return marker.substring(6);
        if (marker.startsWith("hallucination:")) {
            String[] parts = marker.split(":");
            String stage = parts.length > 2 ? parts[2] : "unknown";
            try { stage = texts.stageName(viewer, InsomniaStage.valueOf(stage.toUpperCase(Locale.ROOT))); }
            catch (IllegalArgumentException ignored) { }
            return texts.plain(viewer, "history.hallucination", "effect", parts.length > 1 ? texts.effectName(viewer, parts[1]) : "?", "stage", stage,
                    "fatigue", parts.length > 3 ? parts[3].replace("fatigue=", "") : "?", "debt", parts.length > 4 ? parts[4].replace("debt=", "") : "?");
        }
        String key = marker.equals("sleep_started") ? "history.sleep_started" : marker.equals("sleep_completed") ? "history.sleep_completed"
                : marker.equals("rest_started") ? "history.rest_started" : marker.startsWith("stimulant:") ? "history.stimulant" : "history.sample";
        return texts.plain(viewer, key, "detail", marker.startsWith("stimulant:") ? marker.substring("stimulant:".length()) : "");
    }

    /** Body elements for a view; ids follow meaning (state, fatigue, debt, rested, stimulant, sleeping, hint). */
    static List<Ui.Element<?>> elements(View view, PanelContext ctx, String stageName, String hint, String restedLeft) {
        List<Ui.Element<?>> out = new ArrayList<>();
        out.add(Ui.kv().id("state").row(ctx.text("panel.state"), stageName).row(ctx.text("panel.rested"), restedLeft));
        out.add(Ui.progress(view.fatigue(), 100).id("fatigue").color(FatigueHud.color(view.stage())).segments(5)
                .label(ctx.text("panel.fatigue", "value", fmt(view.fatigue()))));
        out.add(Ui.progress(view.debt(), 100).id("debt").color("#FF7E57C2")
                .label(ctx.text("panel.debt", "value", fmt(view.debt()))));
        if (view.stimulantMinutes() > 0)
            out.add(Ui.text(ctx.text("panel.stimulant", "minutes", view.stimulantMinutes())).id("stimulant").style(Ui.TextStyle.WARN));
        if (view.sleeping()) out.add(Ui.text(ctx.text("panel.sleeping")).id("sleeping").style(Ui.TextStyle.OK));
        out.add(Ui.text(hint).id("hint").style(Ui.TextStyle.MUTED));
        return out;
    }

    static String fmt(double value) { return String.format(Locale.ROOT, "%.1f", value); }
}
