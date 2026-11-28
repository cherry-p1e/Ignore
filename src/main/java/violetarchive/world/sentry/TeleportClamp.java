package violetarchive.world.sentry;

/**
 * Keeps an Archive Sentry near its post: a teleport is allowed only if the
 * destination block centre is within {@code radius} blocks of home.
 */
public final class TeleportClamp {
    private TeleportClamp() {
    }

    /** @param home block coordinates {x, y, z}; null or malformed allows everything */
    public static boolean allowed(int[] home, double x, double y, double z, double radius) {
        if (home == null || home.length < 3) {
            return true;
        }
        double dx = x - (home[0] + 0.5);
        double dy = y - home[1];
        double dz = z - (home[2] + 0.5);
        return dx * dx + dy * dy + dz * dz <= radius * radius;
    }
}
