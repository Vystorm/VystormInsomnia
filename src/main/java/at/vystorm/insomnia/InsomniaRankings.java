package at.vystorm.insomnia;

import Vystorm.vystorm_core._advancedMethods.placeholderHandler.PlaceholderInterface;
import Vystorm.vystorm_core._advancedMethods.placeholderHandler.PlaceholderNamespace;
import Vystorm.vystorm_core._advancedMethods.placeholderHandler.RankingInfo;
import Vystorm.vystorm_core._advancedMethods.placeholderHandler.RankingSource;
import at.vystorm.insomnia.service.SleepCounts;
import java.util.List;
import java.util.function.UnaryOperator;
import org.bukkit.plugin.Plugin;

/**
 * The rankings of Vystorm Insomnia in its placeholder namespace {@code sleep} (Core 0.67.0, capability
 * {@code placeholder-rankings}): {@code sleep:nights} (bed sleeps until fully rested) and {@code sleep:dreams} (Dream
 * Realm visits), both from {@link SleepCounts}. The only class that mentions Core's ranking types; it is loaded only
 * after {@link InsomniaPlaceholders#rankings} checked the capability, so the plugin still loads on an older Core.
 */
final class InsomniaRankings {
    static final String NIGHTS = "nights", DREAMS = "dreams";

    private InsomniaRankings() {}

    static void apply(Plugin owner, PlaceholderInterface registry, boolean nightsOn, boolean dreamsOn, SleepCounts counts, UnaryOperator<String> ref) {
        if (!nightsOn && !dreamsOn) {
            registry.namespace(InsomniaPlaceholders.NAMESPACE).ifPresent(ns -> { ns.removeRanking(NIGHTS); ns.removeRanking(DREAMS); });
            return;
        }
        PlaceholderNamespace ns = registry.register(owner, InsomniaPlaceholders.NAMESPACE);
        if (nightsOn) ns.ranking(NIGHTS, RankingInfo.of(ref.apply("rankings.nights.label"), ref.apply("rankings.nights.description")),
                n -> rows(counts.topNights(n)));
        else ns.removeRanking(NIGHTS);
        if (dreamsOn) ns.ranking(DREAMS, RankingInfo.of(ref.apply("rankings.dreams.label"), ref.apply("rankings.dreams.description")),
                n -> rows(counts.topDreams(n)));
        else ns.removeRanking(DREAMS);
    }

    private static List<RankingSource.Row> rows(List<SleepCounts.Row> rows) {
        return rows.stream().map(r -> new RankingSource.Row(r.player(), r.name(), r.value())).toList();
    }
}
