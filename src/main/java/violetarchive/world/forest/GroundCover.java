package violetarchive.world.forest;

/**
 * Natural-looking forest floor: smooth value noise (two octaves) decides
 * patches instead of a rigid checkerboard. Most ground stays end stone.
 * Amethyst fills the densest spots, ringed by a thin calcite rim that frays
 * into scattered calcite specks towards the end stone, so there are no large
 * bright calcite fields. Deterministic per world seed and position, so
 * neighbouring chunks join seamlessly.
 */
public final class GroundCover {
    public enum Cover { END_STONE, CALCITE, AMETHYST }

    /** Noise above this is amethyst. */
    static final double AMETHYST = 0.68;
    /** Solid calcite rim around amethyst. */
    static final double RIM = 0.61;
    /** Scattered calcite specks fade out below the rim down to here. */
    static final double SPECKS = 0.52;
    private static final long SPECK_SALT = 0x2545F4914F6CDD1DL;

    private GroundCover() {
    }

    public static Cover at(long seed, int x, int z) {
        double n = 0.65 * noise(seed, x / 7.0, z / 7.0) + 0.35 * noise(seed ^ 0x5DEECE66DL, x / 2.5, z / 2.5);
        if (n > AMETHYST) {
            return Cover.AMETHYST;
        }
        if (n > RIM) {
            return Cover.CALCITE;
        }
        if (n > SPECKS) {
            double fray = (n - SPECKS) / (RIM - SPECKS);
            return hash(seed ^ SPECK_SALT, x, z) < fray * 0.8 ? Cover.CALCITE : Cover.END_STONE;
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
