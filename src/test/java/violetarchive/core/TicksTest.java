package violetarchive.core;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class TicksTest {
    @Test
    void neverIsLongAgoForAnyTick() {
        for (long now : new long[] {0, 1, 72_000, Integer.MAX_VALUE, 1L << 40}) {
            assertTrue(now - Ticks.NEVER > 1_000_000, "now " + now);
        }
    }
}
