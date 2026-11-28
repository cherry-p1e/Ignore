package violetarchive.bound;

/**
 * Turns a flight direction toward a desired one by at most a fixed angle per
 * step (the Ink Bolt's homing limit). Directions are unit vectors given as
 * {x, y, z} arrays. Pure math, unit tested.
 */
public final class Steering {
    private Steering() {
    }

    /** Unit vector of (x, y, z); a zero vector becomes +X. */
    public static double[] unit(double x, double y, double z) {
        double len = Math.sqrt(x * x + y * y + z * z);
        if (len < 1.0E-9) {
            return new double[] {1, 0, 0};
        }
        return new double[] {x / len, y / len, z / len};
    }

    /** Angle in degrees between two unit vectors. */
    public static double angle(double[] a, double[] b) {
        double dot = a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
        return Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, dot))));
    }

    /**
     * Rotates unit vector {@code dir} toward unit vector {@code desired} by at
     * most {@code maxDeg} degrees (spherical interpolation) and returns the new
     * unit vector. When the two are opposite, it turns about a horizontal axis.
     */
    public static double[] turn(double[] dir, double[] desired, double maxDeg) {
        double[] a = unit(dir[0], dir[1], dir[2]);
        double[] b = unit(desired[0], desired[1], desired[2]);
        double theta = Math.toRadians(angle(a, b));
        double max = Math.toRadians(Math.max(0, maxDeg));
        if (theta <= max || theta < 1.0E-9) {
            return b;
        }
        if (Math.PI - theta < 1.0E-6) {
            // Opposite: pick any direction perpendicular to a and turn toward it.
            double[] perp = Math.abs(a[1]) < 0.9 ? unit(-a[2], 0, a[0]) : unit(1, 0, 0);
            b = perp;
            theta = Math.PI / 2;
        }
        double t = max / theta;
        double sin = Math.sin(theta);
        double wa = Math.sin((1 - t) * theta) / sin;
        double wb = Math.sin(t * theta) / sin;
        return unit(a[0] * wa + b[0] * wb, a[1] * wa + b[1] * wb, a[2] * wa + b[2] * wb);
    }
}
