package violetarchive.world.frost;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class UndersideTest {
    /** A 10x10 slab: x,z in [5, 15), y from 20 + x (a sloped belly) to 60, plus a 2-thick lip at x = 15. */
    private static boolean occupied(int x, int y, int z) {
        if (z < 5 || z >= 15) {
            return false;
        }
        if (x >= 5 && x < 15) {
            return y >= 20 + x && y <= 60;
        }
        return x == 15 && y >= 59 && y <= 60;
    }

    @Test
    void findsBottomTopAndRim() {
        Underside u = Underside.scan(UndersideTest::occupied, 0, 0, 20, 0, 160, 256);
        assertEquals(25, u.bottom(5, 7));
        assertEquals(34, u.bottom(14, 7));
        assertEquals(60, u.top(10, 10));
        assertEquals(60 - 30 + 1, u.thickness(10, 10));
        assertFalse(u.island(2, 2));
        assertEquals(Underside.NONE, u.bottom(2, 2));
        assertEquals(1, u.rim(5, 10), "edge column");
        assertEquals(4, u.rim(8, 10));
        assertEquals(0, u.rim(2, 2));
        assertTrue(u.rim(10, 10) >= 4);
        assertEquals(Underside.RIM_CAP, u.rim(-50, -50), "outside the window counts as inland");
        assertTrue(u.islands() >= 100);
        assertEquals(60, u.surface(2, 7), "the island surface is seen from a void column beside it");
        assertEquals(Underside.NONE, u.surface(-50, -50));
    }

    @Test
    void thinLipMayBeSteppedOver() {
        Underside u = Underside.scan(UndersideTest::occupied, 0, 0, 20, 0, 160, 256);
        // The two-block lip at x = 15 is thinner than the stride: found or not, never mis-measured.
        if (u.island(15, 10)) {
            assertEquals(59, u.bottom(15, 10));
            assertEquals(60, u.top(15, 10));
        }
    }

    @Test
    void emptyWindow() {
        Underside u = Underside.scan((x, y, z) -> false, 100, 100, 8, 0, 160, 256);
        assertEquals(0, u.islands());
        assertEquals(0, u.rim(103, 103));
    }
}
