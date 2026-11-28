package violetarchive.structure;

/**
 * The "song" an Archive Key sings near its seal: a quiet amethyst chime whose
 * pitch rises as the holder walks closer. Pure math, unit tested.
 */
public final class KeySong {
    /** Lowest pitch, heard at the edge of the range. */
    public static final float LOW = 0.5f;
    /** Highest pitch, heard right at the seal. */
    public static final float HIGH = 2.0f;

    private KeySong() {
    }

    /**
     * Pitch for a holder {@code distance} blocks from the seal, or a negative
     * number when the key is silent (outside {@code range}, or no seal).
     */
    public static float pitch(double distance, double range) {
        if (Double.isNaN(distance) || distance < 0 || range <= 0 || distance > range) {
            return -1;
        }
        double closeness = 1.0 - distance / range;
        return (float) (LOW + (HIGH - LOW) * closeness);
    }

    /** Volume: quiet, a little louder when close. */
    public static float volume(double distance, double range) {
        if (pitch(distance, range) < 0) {
            return 0;
        }
        return (float) (0.25 + 0.25 * (1.0 - distance / range));
    }
}
