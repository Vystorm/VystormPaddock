package at.esoren.vystormpaddock;

import static org.junit.jupiter.api.Assertions.*;

import Vystorm.vystorm_core._advancedMethods.placeholderHandler.PlaceholderRanking;
import Vystorm.vystorm_core._advancedMethods.placeholderHandler.PlaceholderTesting;
import Vystorm.vystorm_core._advancedMethods.placeholderHandler.RankingSource;
import Vystorm.vystorm_core._coreMethods.dataStorage.AtomicFilesInterface;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The rankings paddock:race-records and paddock:courses-finished in Core's placeholders (Core 0.67.0). */
class PaddockRankingsTest {
    private static final List<String> LANGUAGES = List.of("en", "de", "fr", "es", "it", "pt_br", "ru", "zh_cn", "nl", "pl", "id", "ja", "ko", "tr", "vi", "el");
    private static final Plugin PADDOCK = PlaceholderTesting.plugin("VystormPaddock");
    private static final UUID ALEX = UUID.nameUUIDFromBytes("alex".getBytes()), SAM = UUID.nameUUIDFromBytes("sam".getBytes()),
            KIM = UUID.nameUUIDFromBytes("kim".getBytes());

    private static Races.Course course(Races races, String name, boolean ready) {
        Races.Course course = races.create(name, "world", 4);
        course.points().add(new double[]{0, 64, 0});
        if (ready) course.points().add(new double[]{50, 64, 0});
        return course;
    }

    /**
     * Three ready courses and one without a finish. Records: Alex holds two (meadow, river), Sam one (hill: the same time
     * as Kim, set first). Finished: Alex three, Kim and Sam two each (the unfinished draft course does not count).
     */
    private static Races fixture(Path dir) {
        Races races = new Races(dir.resolve("races.yml"), AtomicFilesInterface.DEFAULT);
        Races.Course meadow = course(races, "meadow", true), river = course(races, "river", true), hill = course(races, "hill", true),
                draft = course(races, "draft", false);
        Races.record(meadow, ALEX, "Alex", 40_000, 1);
        Races.record(meadow, SAM, "Sam", 41_000, 2);
        Races.record(river, ALEX, "Alex", 30_000, 3);
        Races.record(river, KIM, "Kim", 35_000, 4);
        Races.record(hill, SAM, "Sam", 50_000, 5);
        Races.record(hill, KIM, "Kim", 50_000, 6);
        Races.record(hill, ALEX, "Alex", 52_000, 7);
        Races.record(draft, KIM, "Kim", 1_000, 8);   // a course without a finish does not count
        return races;
    }

    private static Throwable declare(PlaceholderTesting placeholders, boolean coreHasRankings, boolean on, Races races) {
        return PaddockPlugin.rankings(coreHasRankings, PADDOCK, placeholders::placeholders, on, () -> races, key -> "ref:" + key);
    }

    @Test void givenBestTimes_whenDeclared_thenRecordsAndFinishedCoursesAreRanked(@TempDir Path dir) {
        PlaceholderTesting placeholders = PlaceholderTesting.detached();
        assertNull(declare(placeholders, true, true, fixture(dir)));
        assertEquals(List.of("paddock:courses-finished", "paddock:race-records"),
                placeholders.rankings().stream().map(PlaceholderRanking::id).sorted().toList());

        List<RankingSource.Row> records = placeholders.top("paddock:race-records", 10);
        assertEquals(List.of("Alex", "Sam"), records.stream().map(RankingSource.Row::name).toList());
        assertEquals(List.of(ALEX, SAM), records.stream().map(RankingSource.Row::player).toList());
        assertEquals(List.of(2.0, 1.0), records.stream().map(RankingSource.Row::value).toList());

        List<RankingSource.Row> finished = placeholders.top("paddock:courses-finished", 10);
        assertEquals(List.of("Alex", "Kim", "Sam"), finished.stream().map(RankingSource.Row::name).toList());
        assertEquals(List.of(3.0, 2.0, 2.0), finished.stream().map(RankingSource.Row::value).toList());

        assertEquals("Alex", placeholders.resolve(null, "%vystorm_paddock_top_race-records_1_name%"));
        assertEquals("2", placeholders.resolve(null, "%vystorm_paddock_top_race-records_1_value%"));
        assertEquals("Sam", placeholders.resolve(null, "{paddock:top_courses-finished:3:name}"));
        assertEquals("", placeholders.resolve(null, "%vystorm_paddock_top_race-records_3_name%"));
        assertEquals("ref:rankings.race-records.label", placeholders.ranking("paddock:race-records").orElseThrow().info().label());
        assertEquals("ref:rankings.courses-finished.description", placeholders.ranking("paddock:courses-finished").orElseThrow().info().description());
        assertEquals(List.of(), placeholders.warnings());
    }

    @Test void givenANewRecord_whenAskedAgain_thenTheRankingFollows(@TempDir Path dir) {
        Races races = fixture(dir);
        PlaceholderTesting placeholders = PlaceholderTesting.detached();
        declare(placeholders, true, true, races);
        Races.record(races.get("meadow"), KIM, "Kim", 39_000, 9);
        Races.record(races.get("river"), KIM, "KimNew", 29_000, 10);
        placeholders.advanceTicks(1);
        assertEquals("KimNew", placeholders.resolve(null, "%vystorm_paddock_top_race-records_1_name%"), "the name of the newest time");
        assertEquals("2", placeholders.resolve(null, "%vystorm_paddock_top_race-records_1_raw%"));
    }

    @Test void givenTimesSavedAndReadBack_whenDeclared_thenOfflineRidersAreListed(@TempDir Path dir) throws Exception {
        fixture(dir).save();
        Races again = new Races(dir.resolve("races.yml"), AtomicFilesInterface.DEFAULT);
        again.load();
        PlaceholderTesting placeholders = PlaceholderTesting.detached();
        declare(placeholders, true, true, again);
        assertEquals(List.of("Alex", "Kim", "Sam"), placeholders.top("paddock:courses-finished", 10).stream().map(RankingSource.Row::name).toList());
    }

    @Test void givenTheSwitchOff_whenDeclared_thenNothingIsOfferedAndTurnedOffRankingsAreRemoved(@TempDir Path dir) {
        PlaceholderTesting placeholders = PlaceholderTesting.detached();
        assertNull(declare(placeholders, true, false, fixture(dir)));
        assertTrue(placeholders.rankings().isEmpty());
        assertNull(declare(placeholders, true, true, fixture(dir)));
        assertEquals(2, placeholders.rankings().size());
        assertNull(declare(placeholders, true, false, fixture(dir)));   // reload with rankings.enabled: false
        assertTrue(placeholders.rankings().isEmpty());

        assertTrue(Feature.Switches.without().on(Feature.RANKINGS));
        assertFalse(Feature.Switches.without(Feature.RANKINGS).on(Feature.RANKINGS));
        assertFalse(Feature.Switches.without(Feature.CLAIMS).on(Feature.RANKINGS), "claims.enabled is the master switch");
        assertTrue(Feature.RANKINGS.defaultOn);
    }

    @Test void givenACoreWithoutRankings_whenApplied_thenNothingIsDeclaredAndNothingThrows(@TempDir Path dir) {
        Races races = fixture(dir);
        assertNull(PaddockPlugin.rankings(false, PADDOCK, () -> { throw new AssertionError("an older Core must not be asked"); }, true, () -> races, key -> key));
        assertInstanceOf(NoClassDefFoundError.class,
                PaddockPlugin.rankings(true, PADDOCK, () -> { throw new NoClassDefFoundError("RankingInfo"); }, true, () -> races, key -> key));
        PlaceholderTesting taken = PlaceholderTesting.detached();
        taken.register(PlaceholderTesting.plugin("SomeoneElse"), "paddock");
        assertInstanceOf(IllegalStateException.class, declare(taken, true, true, races));
        assertTrue(taken.rankings().isEmpty());
    }

    @Test void givenNoRacesYet_whenAsked_thenTheRankingsAreEmpty(@TempDir Path dir) {
        assertEquals(List.of(), PaddockRankings.top(null, true, 10));
        assertEquals(List.of(), PaddockRankings.top(new Races(dir.resolve("none.yml"), AtomicFilesInterface.DEFAULT), false, 10));
    }

    @Test void givenEveryLanguage_whenRead_thenBothRankingsHaveALabelAndADescription() {
        for (String code : LANGUAGES) {
            YamlConfiguration lang = YamlConfiguration.loadConfiguration(new File("src/main/resources/lang/" + code + ".yml"));
            for (String key : List.of("race-records", "courses-finished")) {
                assertFalse(lang.getString("rankings." + key + ".label", "").isBlank(), code + " " + key);
                assertFalse(lang.getString("rankings." + key + ".description", "").isBlank(), code + " " + key);
            }
            assertFalse(lang.getString(Feature.RANKINGS.label(), "").isBlank(), code);
            assertFalse(lang.getString(Feature.RANKINGS.description(), "").isBlank(), code);
        }
        YamlConfiguration config = YamlConfiguration.loadConfiguration(new File("src/main/resources/config.yml"));
        assertTrue(config.getBoolean("rankings.enabled", false), "on by default");
        assertEquals("0.91.0", PaddockPlugin.MIN_CORE, "the minimum Core version (YAML checks from Core since 1.27.0)");
    }

    /** Only PaddockRankings may name Core's ranking types: on an older Core a class that does fails to load. */
    @Test void givenTheSources_whenRead_thenOnlyPaddockRankingsNamesCoresRankingTypes() throws Exception {
        List<String> offending = new ArrayList<>();
        try (var files = Files.walk(Path.of("src/main/java"))) {
            for (Path file : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                if (file.getFileName().toString().equals("PaddockRankings.java")) continue;
                String text = Files.readString(file);
                for (String type : List.of("RankingInfo", "RankingSource", "PlaceholderRanking", "removeRanking"))
                    if (java.util.regex.Pattern.compile("\\b" + type + "\\b").matcher(text).find()) offending.add(file.getFileName() + ": " + type);
            }
        }
        assertEquals(List.of(), offending);
    }
}
