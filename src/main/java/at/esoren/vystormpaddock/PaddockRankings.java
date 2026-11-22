package at.esoren.vystormpaddock;

import Vystorm.vystorm_core._advancedMethods.placeholderHandler.PlaceholderInterface;
import Vystorm.vystorm_core._advancedMethods.placeholderHandler.PlaceholderNamespace;
import Vystorm.vystorm_core._advancedMethods.placeholderHandler.RankingInfo;
import Vystorm.vystorm_core._advancedMethods.placeholderHandler.RankingSource;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import org.bukkit.plugin.Plugin;

/**
 * The rankings of Vystorm Paddock in Core's placeholders (Core 0.67.0, capability {@code placeholder-rankings}):
 * {@code paddock:race-records} (courses on which a rider holds the record) and {@code paddock:courses-finished}
 * (courses a rider has a time on). Both are counted from the best times that {@code races.yml} already keeps (rider
 * UUID and name per course), so offline riders are listed from the first start. Only ready courses count.
 *
 * <p>This is the only class that names Core's ranking types. An older Core lacks them, so it is only touched after
 * {@code CoreApi.has("placeholder-rankings")} ({@link PaddockPlugin#rankings}).
 */
final class PaddockRankings {
    static final String RECORDS = "race-records", FINISHED = "courses-finished";

    /** A rider's count so far and the name stored with their newest time. */
    private record Count(String name, long at, int value) {
        Count add(Races.Time time) {
            boolean newer = time.at() >= at && !shown(time).isBlank();
            return new Count(newer || name.isBlank() ? shown(time) : name, Math.max(at, time.at()), value + 1);
        }

        static String shown(Races.Time time) { return time.name() == null || time.name().equals("?") ? "" : time.name(); }
    }

    private PaddockRankings() {}

    /** Declares both rankings when {@code on}, otherwise removes them (switch turned off by a reload). */
    static void apply(Plugin plugin, PlaceholderInterface registry, boolean on, Supplier<Races> races, UnaryOperator<String> ref) {
        if (!on) {
            registry.namespace(PaddockPlaceholders.NAMESPACE).ifPresent(ns -> { ns.removeRanking(RECORDS); ns.removeRanking(FINISHED); });
            return;
        }
        PlaceholderNamespace ns = registry.register(plugin, PaddockPlaceholders.NAMESPACE);
        ns.ranking(RECORDS, RankingInfo.of(ref.apply("rankings.race-records.label"), ref.apply("rankings.race-records.description")),
                n -> top(races.get(), true, n));
        ns.ranking(FINISHED, RankingInfo.of(ref.apply("rankings.courses-finished.label"), ref.apply("rankings.courses-finished.description")),
                n -> top(races.get(), false, n));
    }

    /** The best {@code n} riders by records held ({@code records}) or by courses finished, ties by name; from memory. */
    static List<RankingSource.Row> top(Races races, boolean records, int n) {
        if (races == null) return List.of();
        Map<UUID, Count> counts = new LinkedHashMap<>();
        for (Races.Course course : races.courses()) {
            if (!course.ready()) continue;
            if (records) {
                List<Races.Time> best = Races.top(course, 1);
                if (!best.isEmpty()) add(counts, best.getFirst());
            } else {
                for (Races.Time time : course.times().values()) add(counts, time);
            }
        }
        List<RankingSource.Row> rows = new ArrayList<>(counts.size());
        counts.forEach((rider, count) -> rows.add(new RankingSource.Row(rider, count.name(), count.value())));
        rows.sort(Comparator.comparingDouble(RankingSource.Row::value).reversed().thenComparing(row -> row.name().toLowerCase(Locale.ROOT)));
        return rows.size() > n ? List.copyOf(rows.subList(0, n)) : rows;
    }

    private static void add(Map<UUID, Count> counts, Races.Time time) {
        counts.merge(time.player(), new Count(Count.shown(time), time.at(), 1), (old, ignored) -> old.add(time));
    }
}
