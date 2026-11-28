package violetarchive.world.forest;

/**
 * Natural-looking forest floor: smooth value noise (two octaves) decides
 * patches instead of a rigid checkerboard. Most ground stays end stone, with
 * clumps of calcite and, in the densest spots, amethyst. Deterministic per
 * world seed and position, so neighbouring chunks join seamlessly.
 */
public final class GroundCover {
    public enum Cover { END_STONE, CALCITE, AMETHYST }

    private GroundCover() {
    }

    public static Cover at(long seed, int x, int z) {
        double n = 0.65 * noise(seed, x / 7.0, z / 7.0) + 0.35 * noise(seed ^ 0x5DEECE66DL, x / 2.5, z / 2.5);
        if (n > 0.72) {
            return Cover.AMETHYST;
        }
        if (n > 0.50) {
            return Cover.CALCITE;
        }
        return Cover.END_STONE;
    }

    /** Smooth value noise in 0..1. */
    static double noise(long seed, double x, double z) {
        int x0 = (int) Math.floor(x);
        int z0 = (int) Math.floor(z);
        double fx = smooth(x - x0);
        double fz = smooth(z - z0);
        double a = lerp(hash(seed, x0, z0), hash(seed, x0 + 1, z0), fx);
        double b = lerp(hash(seed, x0, z0 + 1), hash(seed, x0 + 1, z0 + 1), fx);
        return lerp(a, b, fz);
    }

    private static double smooth(double t) {
        return t * t * (3 - 2 * t);
    }

    private static double lerp(double a, double b, double t) {
        return a + (b - a) * t;
    }

    private static double hash(long seed, int x, int z) {
        long h = seed ^ (x * 0x9E3779B97F4A7C15L) ^ (z * 0xC2B2AE3D27D4EB4FL);
        h = (h ^ (h >>> 31)) * 0xBF58476D1CE4E5B9L;
        h = (h ^ (h >>> 29)) * 0x94D049BB133111EBL;
        h ^= h >>> 32;
        return (h >>> 11) * 0x1.0p-53;
    }
}
