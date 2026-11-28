package violetarchive.structure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.EnumMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class BookRollTest {
    @Test
    void weightsSplitTheRollInOrder() {
        assertEquals(BookRoll.Book.RATION, BookRoll.pick(0.0, 40, 40, 20));
        assertEquals(BookRoll.Book.RATION, BookRoll.pick(0.399, 40, 40, 20));
        assertEquals(BookRoll.Book.ANIMA, BookRoll.pick(0.4, 40, 40, 20));
        assertEquals(BookRoll.Book.ANIMA, BookRoll.pick(0.799, 40, 40, 20));
        assertEquals(BookRoll.Book.VINDICTA, BookRoll.pick(0.8, 40, 40, 20));
        assertEquals(BookRoll.Book.VINDICTA, BookRoll.pick(1.0, 40, 40, 20));
    }

    @Test
    void evenGridMatchesTheConfiguredShares() {
        Map<BookRoll.Book, Integer> counts = new EnumMap<>(BookRoll.Book.class);
        int samples = 10_000;
        for (int i = 0; i < samples; i++) {
            counts.merge(BookRoll.pick((i + 0.5) / samples, 40, 40, 20), 1, Integer::sum);
        }
        assertEquals(4000, counts.get(BookRoll.Book.RATION));
        assertEquals(4000, counts.get(BookRoll.Book.ANIMA));
        assertEquals(2000, counts.get(BookRoll.Book.VINDICTA));
    }

    @Test
    void zeroWeightsAreSkipped() {
        assertNull(BookRoll.pick(0.5, 0, 0, 0));
        assertEquals(BookRoll.Book.VINDICTA, BookRoll.pick(0.1, 0, 0, 5));
        assertEquals(BookRoll.Book.ANIMA, BookRoll.pick(0.9, 0, 3, -2));
    }
}
