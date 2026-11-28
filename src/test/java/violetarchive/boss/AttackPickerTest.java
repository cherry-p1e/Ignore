package violetarchive.boss;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;
import org.junit.jupiter.api.Test;

class AttackPickerTest {
    private static final AttackPicker.Rules RULES = new AttackPicker.Rules(20, 5, 60, 10, 0.4);

    private static AttackKind pick(int phase, double dist, int close, boolean lift, List<AttackKind> recent, double roll) {
        return AttackPicker.pick(new AttackPicker.Situation(phase, dist, close, lift, recent), RULES, roll);
    }

    @Test
    void phaseOneThrowsAtRange() {
        assertEquals(AttackKind.HURL, pick(1, 12, 0, true, List.of(), 0.1));
    }

    @Test
    void nothingBeyondThrowingRange() {
        assertNull(pick(1, 25, 0, true, List.of(), 0.1));
    }

    @Test
    void slamNeedsThePlayerToStayClose() {
        assertEquals(AttackKind.HURL, pick(1, 3, 40, true, List.of(), 0.5));
        assertEquals(AttackKind.SLAM, pick(1, 3, 60, true, List.of(), 0.5));
        assertEquals(AttackKind.HURL, pick(1, 7, 200, true, List.of(), 0.5));
    }

    @Test
    void slamAsFallbackWhenNothingCanBeLifted() {
        assertEquals(AttackKind.SLAM, pick(1, 4, 0, false, List.of(), 0.5));
        assertNull(pick(1, 8, 0, false, List.of(), 0.5));
    }

    @Test
    void noAttackThreeTimesInARow() {
        assertNull(pick(1, 12, 0, true, List.of(AttackKind.HURL, AttackKind.HURL), 0.1));
        assertEquals(AttackKind.HURL, pick(1, 12, 0, true, List.of(AttackKind.HURL, AttackKind.SLAM), 0.1));
        assertEquals(AttackKind.HURL, pick(1, 3, 90, true, List.of(AttackKind.SLAM, AttackKind.SLAM), 0.9));
        assertEquals(AttackKind.HURL, pick(2, 6, 0, true, List.of(AttackKind.WAVE, AttackKind.WAVE), 0.0));
    }

    @Test
    void waveOnlyInPhaseTwoAndWithinReach() {
        assertEquals(AttackKind.HURL, pick(1, 6, 0, true, List.of(), 0.0));
        assertEquals(AttackKind.WAVE, pick(2, 6, 0, true, List.of(), 0.0));
        assertEquals(AttackKind.HURL, pick(2, 6, 0, true, List.of(), 0.9));
        assertEquals(AttackKind.HURL, pick(2, 15, 0, true, List.of(), 0.0));
        assertEquals(AttackKind.WAVE, pick(2, 6, 0, false, List.of(), 0.9));
    }
}
