package at.esoren.vystormpaddock;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Random;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Material;
import org.bukkit.event.block.Action;
import org.junit.jupiter.api.Test;

/** Wave 3 wishes: foal stat ranges and chances, relatedness, horn call detection. */
class FoalPlanTest {
    /** Vanilla AbstractHorse.createOffspringAttribute (Paper 1.20.6 bytecode), for a Monte Carlo cross-check. */
    static double vanilla(double a, double b, double min, double max, Random random) {
        a = Math.clamp(a, min, max); b = Math.clamp(b, min, max);
        double margin = 0.15 * (max - min);
        double spread = Math.abs(a - b) + margin * 2;
        double mid = (a + b) / 2;
        double r = (random.nextDouble() + random.nextDouble() + random.nextDouble()) / 3 - 0.5;
        double v = mid + spread * r;
        if (v > max) return max - (v - max);
        if (v < min) return min + (min - v);
        return v;
    }

    @Test void rangeAndBeatChanceMatchVanillaSampling() {
        Random random = new Random(42);
        double[][] pairs = {{0.20, 0.30}, {0.33, 0.335}, {0.1125, 0.1125}, {0.25, 0.25}};
        for (double[] pair : pairs) {
            var foal = HorseComparison.Foal.of(pair[0], pair[1], HorseComparison.MIN_SPEED, HorseComparison.MAX_SPEED);
            double best = Math.max(pair[0], pair[1]);
            int beats = 0, n = 200_000;
            double lo = Double.MAX_VALUE, hi = -Double.MAX_VALUE;
            for (int i = 0; i < n; i++) {
                double v = vanilla(pair[0], pair[1], HorseComparison.MIN_SPEED, HorseComparison.MAX_SPEED, random);
                if (v > best) beats++;
                lo = Math.min(lo, v); hi = Math.max(hi, v);
            }
            assertEquals(beats / (double) n, foal.beatChance(), 0.006, "chance for " + pair[0] + "/" + pair[1]);
            assertTrue(lo >= foal.low() - 1e-9 && hi <= foal.high() + 1e-9, "samples inside the shown range");
            assertTrue(foal.low() >= HorseComparison.MIN_SPEED && foal.high() <= HorseComparison.MAX_SPEED);
        }
    }

    @Test void bestPossibleParentCannotBeBeaten() {
        var foal = HorseComparison.Foal.of(30, 30, HorseComparison.MIN_HEALTH, HorseComparison.MAX_HEALTH);
        assertEquals(0, foal.beatChance());
        assertEquals(30, foal.high(), 1e-9);
    }

    @Test void equalAverageParentsBeatThemselvesAboutHalfTheTime() {
        var foal = HorseComparison.Foal.of(0.7, 0.7, HorseComparison.MIN_JUMP, HorseComparison.MAX_JUMP);
        assertEquals(0.5, foal.beatChance(), 1e-9);
        assertEquals(0.61, foal.low(), 1e-9);
        assertEquals(0.79, foal.high(), 1e-9);
    }

    @Test void kinFromRecordedParents() {
        UUID mare = UUID.randomUUID(), stallion = UUID.randomUUID(), other = UUID.randomUUID();
        UUID foalA = UUID.randomUUID(), foalB = UUID.randomUUID();
        assertEquals(HorseComparison.Kin.PARENT, HorseComparison.kin(mare, Set.of(), foalA, Set.of(mare, stallion)));
        assertEquals(HorseComparison.Kin.PARENT, HorseComparison.kin(foalA, Set.of(mare, stallion), stallion, Set.of()));
        assertEquals(HorseComparison.Kin.FULL_SIBLINGS, HorseComparison.kin(foalA, Set.of(mare, stallion), foalB, Set.of(stallion, mare)));
        assertEquals(HorseComparison.Kin.HALF_SIBLINGS, HorseComparison.kin(foalA, Set.of(mare, stallion), foalB, Set.of(mare, other)));
        assertEquals(HorseComparison.Kin.NONE, HorseComparison.kin(foalA, Set.of(), foalB, Set.of()));
    }

    @Test void onlyAPlayableGoatHornCalls() {
        assertTrue(PaddockPlugin.hornCall(Action.RIGHT_CLICK_AIR, Material.GOAT_HORN, true));
        assertTrue(PaddockPlugin.hornCall(Action.RIGHT_CLICK_BLOCK, Material.GOAT_HORN, true));
        assertFalse(PaddockPlugin.hornCall(Action.LEFT_CLICK_AIR, Material.GOAT_HORN, true));
        assertFalse(PaddockPlugin.hornCall(Action.RIGHT_CLICK_AIR, Material.GOAT_HORN, false));
        assertFalse(PaddockPlugin.hornCall(Action.RIGHT_CLICK_AIR, Material.STICK, true));
        assertFalse(PaddockPlugin.hornCall(Action.RIGHT_CLICK_AIR, null, true));
    }
}
