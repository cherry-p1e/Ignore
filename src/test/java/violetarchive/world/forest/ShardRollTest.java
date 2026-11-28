package violetarchive.world.forest;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.function.DoubleSupplier;
import org.junit.jupiter.api.Test;

class ShardRollTest {
    private final ShardRoll roll = new ShardRoll(1.0, 0.35, 0.33, 3);

    private static DoubleSupplier seq(Double... values) {
        Deque<Double> queue = new ArrayDeque<>(List.of(values));
        return () -> queue.isEmpty() ? 0.99 : queue.poll();
    }

    @Test
    void clusterAlwaysGivesOne() {
        assertEquals(1, roll.roll(true, 0, false, seq(0.999)));
    }

    @Test
    void largeBudUsesLowerChance() {
        assertEquals(1, roll.roll(false, 0, false, seq(0.34)));
        assertEquals(0, roll.roll(false, 0, false, seq(0.35)));
    }

    @Test
    void fortuneAddsOnePerSuccessfulLevel() {
        assertEquals(3, roll.roll(true, 3, false, seq(0.0, 0.1, 0.9, 0.2)));
        assertEquals(4, roll.roll(true, 3, false, seq(0.0, 0.0, 0.0, 0.0)));
        assertEquals(4, roll.roll(true, 10, false, seq(0.0, 0.0, 0.0, 0.0, 0.0, 0.0)));
    }

    @Test
    void missedBaseRollIgnoresFortuneAndSilkTouchGivesNone() {
        assertEquals(0, roll.roll(false, 3, false, seq(0.9, 0.0, 0.0, 0.0)));
        assertEquals(0, roll.roll(true, 3, true, seq(0.0, 0.0, 0.0, 0.0)));
    }
}
