package violetarchive.item;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import violetarchive.item.ParryWindow.Outcome;

class ParryWindowTest {
    @Test
    void hitInsideTheWindowIsAParry() {
        assertEquals(Outcome.PARRY, ParryWindow.decide(true, 0, 6, false, true));
        assertEquals(Outcome.PARRY, ParryWindow.decide(true, 6, 6, false, true));
    }

    @Test
    void lateHitIsAnOrdinaryBlock() {
        assertEquals(Outcome.BLOCK, ParryWindow.decide(true, 7, 6, false, true));
        assertEquals(Outcome.BLOCK, ParryWindow.decide(true, 400, 6, false, true));
    }

    @Test
    void cooldownTurnsAParryIntoABlock() {
        assertEquals(Outcome.BLOCK, ParryWindow.decide(true, 2, 6, true, true));
    }

    @Test
    void notRaisedOrFromBehindIsNothing() {
        assertEquals(Outcome.NONE, ParryWindow.decide(false, 2, 6, false, true));
        assertEquals(Outcome.NONE, ParryWindow.decide(true, 2, 6, false, false));
    }

    @Test
    void frontIsTheHalfThePlayerFaces() {
        assertTrue(ParryWindow.frontal(0, 1, 0, 5));
        assertTrue(ParryWindow.frontal(0, 1, 5, 0.01));
        assertTrue(ParryWindow.frontal(0, 1, 5, 0));
        assertFalse(ParryWindow.frontal(0, 1, 0, -5));
        assertFalse(ParryWindow.frontal(1, 0, -3, 1));
        assertTrue(ParryWindow.frontal(0, 1, 0, 0));
    }
}
