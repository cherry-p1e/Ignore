package violetarchive.world.forest;

/**
 * The open forest floor: end stone, calm. The only accent is amethyst, and
 * most of it is laid by the grower under crowns, where the crystal above
 * explains it (see {@code ForestGrower#shed}). Here it only adds rare, large
 * patches where an old crown once stood: a 10-block noise (with a quarter of
 * 4-block detail for a ragged rim) above {@link #AMETHYST}, about 3 % of the
 * ground, so nothing reads as confetti. Deterministic per world seed and
 * position, so neighbouring chunks join seamlessly.
 */
public final class GroundCover {
    public enum Cover { END_STONE, AMETHYST }

    /** Noise above this is an amethyst patch. */
    static final double AMETHYST = 0.81;
    private static final long DETAIL_SALT = 0x5DEECE66DL;

    private GroundCover() {
    }

    public static Cover at(long seed, int x, int z) {
        double n = 0.75 * noise(seed, x / 10.0, z / 10.0) + 0.25 * noise(seed ^ DETAIL_SALT, x / 4.0, z / 4.0);
        return n > AMETHYST ? Cover.AMETHYST : Cover.END_STONE;
    }

    /** Smooth value noise in 0..1. */
    public static double noise(long seed, double x, double z) {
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

    public static double hash(long seed, int x, int z) {
        long h = seed ^ (x * 0x9E3779B97F4A7C15L) ^ (z * 0xC2B2AE3D27D4EB4FL);
        h = (h ^ (h >>> 31)) * 0xBF58476D1CE4E5B9L;
        h = (h ^ (h >>> 29)) * 0x94D049BB133111EBL;
        h ^= h >>> 32;
        return (h >>> 11) * 0x1.0p-53;
    }
}
