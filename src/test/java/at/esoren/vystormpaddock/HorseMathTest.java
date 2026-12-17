package at.esoren.vystormpaddock;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class HorseMathTest {
    @Test void givenRestSwitchedOff_whenAskingForRestTime_thenThereIsNone() {
        assertEquals(0, HorseMath.restMillis(10, false));
    }

    @Test void givenMinutes_whenAskingForRestTime_thenTheyAreMillisAndNeverNegative() {
        assertEquals(600_000L, HorseMath.restMillis(10, true));
        assertEquals(0, HorseMath.restMillis(-5, true));
    }

    @Test void givenHalfTheRestTime_whenHealing_thenHalfTheMissingHealthComesBack() {
        assertEquals(15.0, HorseMath.restedHealth(10, 20, 30_000, 60_000), 1e-9);
    }

    @Test void givenMoreThanTheRestTime_whenHealing_thenHealthStopsAtTheMaximum() {
        assertEquals(20.0, HorseMath.restedHealth(10, 20, 600_000, 60_000), 1e-9);
    }

    @Test void givenNoHealingOrAFullAnimal_whenHealing_thenHealthStaysAsStored() {
        assertEquals(10.0, HorseMath.restedHealth(10, 20, 30_000, 0), 1e-9);
        assertEquals(25.0, HorseMath.restedHealth(25, 20, 30_000, 60_000), 1e-9);
        assertEquals(10.0, HorseMath.restedHealth(10, 20, 0, 60_000), 1e-9);
    }

    @Test void givenTheSpeedAttribute_whenConverting_thenItIsBlocksPerSecond() {
        assertEquals(42.16 * 0.3375, HorseMath.blocksPerSecond(0.3375), 1e-9);
    }

    @Test void givenFullJumpStrength_whenConverting_thenTheHorseJumpsAboutFiveBlocks() {
        assertEquals(5.29, HorseMath.jumpHeight(1.0), 0.01);
        assertTrue(HorseMath.jumpHeight(0.5) < HorseMath.jumpHeight(0.7));
    }

    @Test void givenVanillaMinimaAndMaxima_whenRating_thenTheScoreSpansZeroToHundred() {
        assertEquals(0, HorseMath.rating(0.1125, 0.4, 15));
        assertEquals(100, HorseMath.rating(0.3375, 1.0, 30));
        assertEquals(50, HorseMath.rating(0.225, 0.7, 22.5));
    }

    @Test void givenValuesOutsideTheVanillaRange_whenRating_thenEachPartIsClamped() {
        assertEquals(0, HorseMath.rating(0, 0, 0));
        assertEquals(100, HorseMath.rating(1, 5, 100));
    }
}
