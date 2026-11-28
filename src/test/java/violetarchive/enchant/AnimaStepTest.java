package violetarchive.enchant;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class AnimaStepTest {
    @Test
    void followsOnlyBetweenMinimumAndFollowDistance() {
        assertTrue(AnimaStep.shouldFollow(5, 8, 2.5));
        assertTrue(AnimaStep.shouldFollow(8, 8, 2.5));
        assertFalse(AnimaStep.shouldFollow(8.1, 8, 2.5));
        assertFalse(AnimaStep.shouldFollow(2.5, 8, 2.5));
        assertFalse(AnimaStep.shouldFollow(1, 8, 2.5));
    }

    @Test
    void stepsAlongTheFartherAxisOnLevelGroundFirst() {
        assertArrayEquals(new int[] {1, 0, 0}, AnimaStep.choose(4, 1, (x, y, z) -> true));
        assertArrayEquals(new int[] {0, 0, -1}, AnimaStep.choose(1, -4, (x, y, z) -> true));
        assertArrayEquals(new int[] {-1, 0, 0}, AnimaStep.choose(-3, 3, (x, y, z) -> true));
    }

    @Test
    void climbsThenDescends() {
        assertArrayEquals(new int[] {1, 1, 0}, AnimaStep.choose(4, 0, (x, y, z) -> y == 1));
        assertArrayEquals(new int[] {1, -1, 0}, AnimaStep.choose(4, 0, (x, y, z) -> y == -1));
    }

    @Test
    void triesTheOtherAxisWhenTheOwnerIsOffToTheSide() {
        assertArrayEquals(new int[] {0, 0, 1}, AnimaStep.choose(4, 2, (x, y, z) -> x == 0));
        assertNull(AnimaStep.choose(4, 0.2, (x, y, z) -> x == 0));
    }

    @Test
    void blockedEverywhere() {
        assertNull(AnimaStep.choose(4, 4, (x, y, z) -> false));
    }
}
