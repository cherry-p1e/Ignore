package violetarchive.enchant;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;
import violetarchive.enchant.RationChoice.Food;

class RationChoiceTest {
    private static final Food BREAD = Food.plain(5, 6.0f);
    private static final Food STEAK = Food.plain(8, 12.8f);
    private static final Food COOKIE = Food.plain(2, 0.4f);
    private static final Food ROTTEN = new Food(4, 0.8f, true, false, 0);
    private static final Food GOLDEN = new Food(4, 9.6f, false, true, 18);
    private static final Food NOTCH = new Food(4, 9.6f, false, true, 900);

    @Test
    void neverWastesHunger() {
        assertEquals(-1, RationChoice.choose(19, false, 6, List.of(BREAD, STEAK)));
        assertEquals(0, RationChoice.choose(15, false, 6, List.of(BREAD, STEAK)));
        assertEquals(-1, RationChoice.choose(16, false, 6, List.of(BREAD, STEAK)));
    }

    @Test
    void biggestFoodThatFitsWins() {
        assertEquals(1, RationChoice.choose(12, false, 6, List.of(BREAD, STEAK, COOKIE)));
        assertEquals(2, RationChoice.choose(17, false, 6, List.of(BREAD, STEAK, COOKIE)));
    }

    @Test
    void tieGoesToSaturation() {
        Food poor = Food.plain(5, 1f);
        assertEquals(1, RationChoice.choose(10, false, 6, List.of(poor, BREAD)));
    }

    @Test
    void neverEatsHarmfulFood() {
        assertEquals(-1, RationChoice.choose(0, false, 6, List.of(ROTTEN)));
        assertEquals(-1, RationChoice.choose(10, true, 6, List.of(ROTTEN)));
        assertEquals(1, RationChoice.choose(10, false, 6, List.of(ROTTEN, COOKIE)));
    }

    @Test
    void remediesOnlyAtLowHealthWeakestFirst() {
        assertEquals(-1, RationChoice.choose(10, false, 6, List.of(GOLDEN)));
        assertEquals(-1, RationChoice.choose(0, false, 6, List.of(GOLDEN)));
        assertEquals(1, RationChoice.choose(20, true, 6, List.of(NOTCH, GOLDEN)));
        assertEquals(0, RationChoice.choose(15, false, 6, List.of(BREAD, GOLDEN)));
    }

    @Test
    void starvingEatsLeastOverflow() {
        Food feast = Food.plain(18, 10f);
        Food huge = Food.plain(20, 10f);
        assertEquals(-1, RationChoice.choose(7, false, 6, List.of(feast, huge)));
        assertEquals(1, RationChoice.choose(6, false, 6, List.of(huge, feast)));
    }

    @Test
    void emptyBoxOrFullHunger() {
        assertEquals(-1, RationChoice.choose(5, false, 6, List.of()));
        assertEquals(-1, RationChoice.choose(20, false, 6, List.of(COOKIE)));
    }
}
