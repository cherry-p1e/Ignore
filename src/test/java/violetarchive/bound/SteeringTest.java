package violetarchive.bound;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SteeringTest {
    @Test
    void smallTurnReachesTarget() {
        double[] dir = {1, 0, 0};
        double[] want = Steering.unit(1, 0, Math.tan(Math.toRadians(3)));
        assertArrayEquals(want, Steering.turn(dir, want, 4), 1e-9);
    }

    @Test
    void largeTurnIsCapped() {
        double[] dir = {1, 0, 0};
        double[] want = {0, 0, 1};
        double[] next = Steering.turn(dir, want, 4);
        assertEquals(4, Steering.angle(dir, next), 1e-6);
        assertEquals(86, Steering.angle(next, want), 1e-6);
        assertEquals(1, Math.sqrt(next[0] * next[0] + next[1] * next[1] + next[2] * next[2]), 1e-9);
    }

    @Test
    void oppositeDirectionStillTurnsByTheCap() {
        double[] dir = {1, 0, 0};
        double[] next = Steering.turn(dir, new double[] {-1, 0, 0}, 4);
        assertEquals(4, Steering.angle(dir, next), 1e-6);
    }

    @Test
    void repeatedStepsConvergeAtTheCap() {
        double[] dir = {1, 0, 0};
        double[] want = {0, 0, 1};
        int steps = 0;
        while (Steering.angle(dir, want) > 1e-6 && steps < 100) {
            double[] next = Steering.turn(dir, want, 4);
            assertTrue(Steering.angle(dir, next) <= 4 + 1e-9);
            dir = next;
            steps++;
        }
        assertEquals(23, steps, "90 degrees at 4 per step");
    }

    @Test
    void zeroCapNeverTurns() {
        double[] dir = {0, 0, 1};
        assertArrayEquals(dir, Steering.turn(dir, new double[] {1, 0, 0}, 0), 1e-9);
    }
}
