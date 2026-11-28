package violetarchive.bound;

/**
 * The Custodian's guard: a hit is blocked when its source lies inside the
 * front arc. Minecraft yaw: 0 faces +Z, 90 faces -X. Pure math, unit tested.
 */
public final class GuardArc {
    private GuardArc() {
    }

    /**
     * @param yawDeg      the Custodian's body yaw
     * @param dx          source x minus Custodian x
     * @param dz          source z minus Custodian z
     * @param arcDeg      full width of the guarded arc (100 = 50 each side)
     * @return true if the source is inside the arc; a source right on top counts as inside
     */
    public static boolean covers(double yawDeg, double dx, double dz, double arcDeg) {
        double len = Math.hypot(dx, dz);
        if (len < 1.0E-3) {
            return true;
        }
        return angleOff(yawDeg, dx, dz) <= arcDeg / 2 + 1.0E-9;
    }

    /** Absolute angle in degrees (0..180) between the facing for {@code yawDeg} and the direction (dx, dz). */
    public static double angleOff(double yawDeg, double dx, double dz) {
        double len = Math.hypot(dx, dz);
        if (len < 1.0E-9) {
            return 0;
        }
        double yaw = Math.toRadians(yawDeg);
        double fx = -Math.sin(yaw);
        double fz = Math.cos(yaw);
        double cos = (fx * dx + fz * dz) / len;
        return Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, cos))));
    }

    /** The yaw that faces direction (dx, dz). */
    public static float yawTowards(double dx, double dz) {
        return (float) Math.toDegrees(Math.atan2(-dx, dz));
    }

    /** Smallest absolute difference between two yaws, 0..180. */
    public static double yawDelta(double a, double b) {
        double d = ((a - b) % 360 + 540) % 360 - 180;
        return Math.abs(d);
    }
}
