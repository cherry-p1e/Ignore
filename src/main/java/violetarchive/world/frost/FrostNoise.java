package violetarchive.world.frost;

import java.util.Arrays;
import violetarchive.world.forest.GroundCover;

/**
 * Where the frozen underside is, and how strongly. A slow two-octave value
 * noise (about 240 blocks per lattice cell) is compared with a threshold
 * chosen so that {@code coverage} of the outer End lies above it. Just above
 * the threshold the intensity ramps from 0 to 1, so frost thins out over a
 * few dozen blocks instead of stopping at a cell wall, and an island that
 * straddles the edge is frozen on one side and only rimed on the other.
 * Nothing near the central island (1024 blocks) freezes; the ramp in starts
 * there and is complete at 1152. Pure and immutable: safe on world-generation
 * threads.
 */
public final class FrostNoise {
    static final double SCALE = 240.0;
    static final double DETAIL = 80.0;
    /** Width of the fade above the threshold, in noise units. */
    static final double EDGE = 0.07;
    static final long ORIGIN_LIMIT = 1024L;
    static final long ORIGIN_FULL = 1152L;
    private static final long SALT = 0x6A09E667F3BCC909L;
    private static final long DETAIL_SALT = 0xBB67AE8584CAA73BL;

    private final long seed;
    private final double coverage;
    private final double threshold;

    public FrostNoise(long seed, double coverage) {
        this.seed = seed;
        this.coverage = Math.max(0.0, Math.min(1.0, coverage));
        this.threshold = quantile(seed, 1.0 - this.coverage);
    }

    public long seed() {
        return seed;
    }

    public double coverage() {
        return coverage;
    }

    double raw(int x, int z) {
        return 0.72 * GroundCover.noise(seed ^ SALT, x / SCALE, z / SCALE)
                + 0.28 * GroundCover.noise(seed ^ DETAIL_SALT, x / DETAIL, z / DETAIL);
    }

    /** 0 (no frost) to 1 (full frost) at a block column. */
    public double intensity(int x, int z) {
        if (coverage <= 0) {
            return 0;
        }
        long d2 = (long) x * x + (long) z * z;
        if (d2 <= ORIGIN_LIMIT * ORIGIN_LIMIT) {
            return 0;
        }
        double t = smooth((raw(x, z) - threshold) / EDGE);
        if (d2 < ORIGIN_FULL * ORIGIN_FULL) {
            double d = Math.sqrt(d2);
            t *= smooth((d - ORIGIN_LIMIT) / (double) (ORIGIN_FULL - ORIGIN_LIMIT));
        }
        return t;
    }

    /** Highest intensity sampled over a chunk (every 4 blocks, edges included). */
    public double chunkMax(int chunkX, int chunkZ) {
        int baseX = chunkX << 4;
        int baseZ = chunkZ << 4;
        double best = 0;
        for (int dx = 0; dx <= 16; dx += 4) {
            for (int dz = 0; dz <= 16; dz += 4) {
                best = Math.max(best, intensity(baseX + Math.min(dx, 15), baseZ + Math.min(dz, 15)));
            }
        }
        return best;
    }

    static double smooth(double t) {
        if (t <= 0) {
            return 0;
        }
        if (t >= 1) {
            return 1;
        }
        return t * t * (3 - 2 * t);
    }

    /** The noise value under which {@code q} of the world lies, from a fixed sample grid. */
    private static double quantile(long seed, double q) {
        int n = 160;
        double[] values = new double[n * n];
        FrostNoise probe = new FrostNoise(seed);
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                values[i * n + j] = probe.raw(i * 97 + 13, j * 89 - 7000);
            }
        }
        Arrays.sort(values);
        int index = (int) Math.round(q * (values.length - 1));
        return values[Math.max(0, Math.min(values.length - 1, index))];
    }

    /** Sampling helper: raw noise only. */
    private FrostNoise(long seed) {
        this.seed = seed;
        this.coverage = 0;
        this.threshold = 0;
    }
}
