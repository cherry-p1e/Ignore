package violetarchive.boss;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class RingBandTest {
    @Test
    void groundedTargetInsideTheBandIsHit() {
        assertTrue(RingBand.hits(3.0, 3.4, 0.3, 3.2, 64.0, 64.0, 0.6, true));
    }

    @Test
    void sweptBandCatchesTargetBetweenTicks() {
        assertTrue(RingBand.hits(2.0, 3.0, 0.1, 2.5, 64.0, 64.0, 0.6, true));
    }

    @Test
    void outsideTheBandIsSafe() {
        assertFalse(RingBand.hits(3.0, 3.4, 0.3, 4.5, 64.0, 64.0, 0.6, true));
        assertFalse(RingBand.hits(3.0, 3.4, 0.3, 1.0, 64.0, 64.0, 0.6, true));
    }

    @Test
    void jumpingOverTheRingIsSafe() {
        assertFalse(RingBand.hits(3.0, 3.4, 0.3, 3.2, 64.3, 64.0, 0.6, false));
        assertFalse(RingBand.hits(3.0, 3.4, 0.3, 3.2, 64.7, 64.0, 0.6, true));
    }

    @Test
    void farBelowTheRingIsSafe() {
        assertFalse(RingBand.hits(3.0, 3.4, 0.3, 3.2, 60.0, 64.0, 0.6, true));
    }
}
