package violetarchive.world.forest;

import java.util.function.IntPredicate;

/**
 * Finds the top of a block column without reading every height. The scan
 * steps down {@code stride} blocks at a time until it lands in an occupied
 * block, then climbs back to the exact top. Anything thinner than the stride
 * that floats above the first thick layer can be skipped, which is fine for
 * End islands (their tops are many blocks thick).
 */
public final class ColumnScan {
    /** Returned when the column has no occupied block. */
    public static final int NONE = Integer.MIN_VALUE;

    private ColumnScan() {
    }

    /**
     * @param minY     lowest height to look at (inclusive)
     * @param maxY     highest height (exclusive)
     * @param stride   step size, at least 1
     * @param occupied true for heights that count as ground
     * @return the exact highest occupied height reached by the scan, or {@link #NONE}
     */
    public static int top(int minY, int maxY, int stride, IntPredicate occupied) {
        int step = Math.max(1, stride);
        if (maxY - 1 < minY) {
            return NONE;
        }
        int y = maxY - 1;
        while (true) {
            if (occupied.test(y)) {
                while (y + 1 < maxY && occupied.test(y + 1)) {
                    y++;
                }
                return y;
            }
            if (y == minY) {
                return NONE;
            }
            y = Math.max(minY, y - step);
        }
    }
}
