package violetarchive.boss;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.Test;

class StraightFlightTest {
    @Test
    void movesInAStraightLineAtFixedSpeed() {
        StraightFlight f = new StraightFlight(new Vector(0, 0, 0), new Vector(10, 0, 0), 0.5, 24);
        for (int i = 0; i < 4; i++) {
            f.advance();
        }
        assertEquals(2.0, f.position().getX(), 1e-9);
        assertEquals(0.0, f.position().getY(), 1e-9);
        assertEquals(0.0, f.position().getZ(), 1e-9);
    }

    @Test
    void keepsGoingPastTheAimPointUntilTheRangeIsSpent() {
        StraightFlight f = new StraightFlight(new Vector(0, 0, 0), new Vector(0, 0, 1), 0.6, 3);
        int steps = 0;
        while (!f.spent()) {
            f.advance();
            steps++;
        }
        assertEquals(5, steps);
        assertEquals(3.0, f.position().getZ(), 1e-9);
        assertEquals(3.0, f.travelled(), 1e-9);
    }

    @Test
    void degenerateAimFallsDown() {
        StraightFlight f = new StraightFlight(new Vector(1, 5, 1), new Vector(1, 5, 1), 0.5, 4);
        f.advance();
        assertEquals(4.5, f.position().getY(), 1e-9);
    }

    @Test
    void sweptHitCatchesFastPassThroughButNotNearMiss() {
        BoundingBox player = new BoundingBox(-0.3, 0, -0.3, 0.3, 1.8, 0.3);
        assertTrue(StraightFlight.sweptHit(player, new Vector(-2, 1, 0), new Vector(2, 1, 0), 0.4));
        assertFalse(StraightFlight.sweptHit(player, new Vector(-2, 1, 1.0), new Vector(2, 1, 1.0), 0.4));
        assertTrue(StraightFlight.sweptHit(player, new Vector(-2, 1, 0.65), new Vector(2, 1, 0.65), 0.4));
    }

    @Test
    void distanceToSegment() {
        Vector a = new Vector(0, 0, 0);
        Vector b = new Vector(4, 0, 0);
        assertEquals(0.5, StraightFlight.distanceToSegment(new Vector(2, 0.5, 0), a, b), 1e-9);
        assertEquals(1.0, StraightFlight.distanceToSegment(new Vector(5, 0, 0), a, b), 1e-9);
    }
}
