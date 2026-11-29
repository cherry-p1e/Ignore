package violetarchive.world.frost;

/**
 * Shape of the island bellies in a square window of block columns (the chunk
 * plus a margin). Per column: the lowest occupied block (the underside seen
 * from the void), the top of the mass that starts there, and the distance to
 * the nearest empty column (the rim). Built from a {@link Probe}, so it works
 * on a {@code LimitedRegion} and on test worlds alike.
 *
 * <p>The bottom is found by climbing from the world floor in steps of
 * {@link #STRIDE}, then stepping back to the exact block; the top by climbing
 * on from there. A lip thinner than the stride can be stepped over and then
 * counts as empty; that only shifts the rim by a block.
 */
public final class Underside {
    public static final int NONE = Integer.MIN_VALUE;
    static final int STRIDE = 4;
    /** Rim distances are capped here (in blocks). */
    public static final int RIM_CAP = 16;

    /** Read access to the world. */
    public interface Probe {
        /** Anything that is not air. */
        boolean occupied(int x, int y, int z);
    }

    final int minX;
    final int minZ;
    final int size;
    private final int[] bottom;
    private final int[] top;
    private final int[] rim;
    private final int[] surface;
    private int islands;

    private Underside(int minX, int minZ, int size) {
        this.minX = minX;
        this.minZ = minZ;
        this.size = size;
        this.bottom = new int[size * size];
        this.top = new int[size * size];
        this.rim = new int[size * size];
        this.surface = new int[size * size];
    }

    /**
     * Scans {@code size x size} columns from ({@code minX}, {@code minZ}).
     * The bottom is searched from {@code minY} (inclusive) to {@code scanTop}
     * (exclusive), so a column with nothing below {@code scanTop} is empty;
     * tops are followed up to {@code maxY} (exclusive).
     */
    public static Underside scan(Probe probe, int minX, int minZ, int size, int minY, int scanTop, int maxY) {
        Underside u = new Underside(minX, minZ, size);
        for (int i = 0; i < size; i++) {
            for (int j = 0; j < size; j++) {
                int x = minX + i;
                int z = minZ + j;
                int b = bottomOf(probe, x, z, minY, scanTop);
                int k = i * size + j;
                u.bottom[k] = b;
                u.top[k] = b == NONE ? NONE : topOf(probe, x, z, b, maxY);
                if (b != NONE) {
                    u.islands++;
                }
            }
        }
        u.rims();
        u.surfaces();
        return u;
    }

    private static int bottomOf(Probe probe, int x, int z, int minY, int scanTop) {
        int y = minY;
        while (y < scanTop) {
            if (probe.occupied(x, y, z)) {
                while (y - 1 >= minY && probe.occupied(x, y - 1, z)) {
                    y--;
                }
                return y;
            }
            y += STRIDE;
        }
        return NONE;
    }

    private static int topOf(Probe probe, int x, int z, int bottom, int limit) {
        int y = bottom;
        while (y + STRIDE < limit && probe.occupied(x, y + STRIDE, z)) {
            y += STRIDE;
        }
        while (y + 1 < limit && probe.occupied(x, y + 1, z)) {
            y++;
        }
        return y;
    }

    /** Two-pass chamfer distance (orthogonal 3, diagonal 4, divided by 3) to the nearest empty column. */
    private void rims() {
        int inf = RIM_CAP * 3 + 3;
        for (int k = 0; k < rim.length; k++) {
            rim[k] = bottom[k] == NONE ? 0 : inf;
        }
        for (int i = 0; i < size; i++) {
            for (int j = 0; j < size; j++) {
                int k = i * size + j;
                if (rim[k] == 0) {
                    continue;
                }
                int best = rim[k];
                if (i > 0) {
                    best = Math.min(best, rim[k - size] + 3);
                    if (j > 0) {
                        best = Math.min(best, rim[k - size - 1] + 4);
                    }
                    if (j < size - 1) {
                        best = Math.min(best, rim[k - size + 1] + 4);
                    }
                }
                if (j > 0) {
                    best = Math.min(best, rim[k - 1] + 3);
                }
                rim[k] = best;
            }
        }
        for (int i = size - 1; i >= 0; i--) {
            for (int j = size - 1; j >= 0; j--) {
                int k = i * size + j;
                if (rim[k] == 0) {
                    continue;
                }
                int best = rim[k];
                if (i < size - 1) {
                    best = Math.min(best, rim[k + size] + 3);
                    if (j < size - 1) {
                        best = Math.min(best, rim[k + size + 1] + 4);
                    }
                    if (j > 0) {
                        best = Math.min(best, rim[k + size - 1] + 4);
                    }
                }
                if (j < size - 1) {
                    best = Math.min(best, rim[k + 1] + 3);
                }
                rim[k] = best;
            }
        }
        for (int k = 0; k < rim.length; k++) {
            rim[k] = Math.min(RIM_CAP, (rim[k] + 2) / 3);
        }
    }

    /** Highest top within {@link #SURFACE_REACH} columns (a separable max filter), NONE where no island is near. */
    private void surfaces() {
        int[] rows = new int[size * size];
        for (int i = 0; i < size; i++) {
            for (int j = 0; j < size; j++) {
                int best = NONE;
                for (int d = -SURFACE_REACH; d <= SURFACE_REACH; d++) {
                    int jj = j + d;
                    if (jj >= 0 && jj < size) {
                        best = Math.max(best, top[i * size + jj]);
                    }
                }
                rows[i * size + j] = best;
            }
        }
        for (int i = 0; i < size; i++) {
            for (int j = 0; j < size; j++) {
                int best = NONE;
                for (int d = -SURFACE_REACH; d <= SURFACE_REACH; d++) {
                    int ii = i + d;
                    if (ii >= 0 && ii < size) {
                        best = Math.max(best, rows[ii * size + j]);
                    }
                }
                surface[i * size + j] = best;
            }
        }
    }

    /** Columns around a spot that count for the local island surface. */
    public static final int SURFACE_REACH = 6;

    /**
     * The island's surface level around a column: the highest top within
     * {@link #SURFACE_REACH} columns. On a convex flank every column's own
     * top is just above its side faces, so depth under the island is
     * measured from this instead. NONE where no island is near.
     */
    public int surface(int x, int z) {
        return contains(x, z) ? surface[index(x, z)] : NONE;
    }

    public boolean contains(int x, int z) {
        return x >= minX && z >= minZ && x < minX + size && z < minZ + size;
    }

    private int index(int x, int z) {
        return (x - minX) * size + (z - minZ);
    }

    /** Lowest occupied block of the column, or {@link #NONE} (empty or outside the window). */
    public int bottom(int x, int z) {
        return contains(x, z) ? bottom[index(x, z)] : NONE;
    }

    /** Top of the mass that starts at {@link #bottom}, or {@link #NONE}. */
    public int top(int x, int z) {
        return contains(x, z) ? top[index(x, z)] : NONE;
    }

    /** Blocks from bottom to top inclusive; 0 for an empty column. */
    public int thickness(int x, int z) {
        int b = bottom(x, z);
        return b == NONE ? 0 : top(x, z) - b + 1;
    }

    /** Distance to the nearest empty column (0 = empty, 1 = at the rim), capped at {@link #RIM_CAP}; outside the window {@link #RIM_CAP}. */
    public int rim(int x, int z) {
        return contains(x, z) ? rim[index(x, z)] : RIM_CAP;
    }

    public boolean island(int x, int z) {
        return bottom(x, z) != NONE;
    }

    /** Number of island columns in the window. */
    public int islands() {
        return islands;
    }
}
