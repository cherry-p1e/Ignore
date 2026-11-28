package violetarchive.bound;

/**
 * Attack hit tests on the horizontal plane, in plain numbers so they can be
 * unit tested. The forward direction is the yaw locked before the active
 * frame, never the current facing. Targets are treated as circles of radius
 * {@code bodyRadius} (half a player's width), so a hitbox matches the visible
 * weapon plus a small margin.
 */
public final class HitShapes {
    /** Half the width of a player's bounding box. */
    public static final double BODY = 0.3;

    private HitShapes() {
    }

    /**
     * A straight band in front: {@code length} long, {@code width} wide.
     * dx/dz: target minus attacker.
     */
    public static boolean inLine(double yawDeg, double dx, double dz, double length, double width) {
        double yaw = Math.toRadians(yawDeg);
        double fx = -Math.sin(yaw);
        double fz = Math.cos(yaw);
        double along = dx * fx + dz * fz;
        double side = Math.abs(dx * fz - dz * fx);
        return along >= -BODY && along <= length + BODY && side <= width / 2 + BODY;
    }

    /** A wedge of {@code arcDeg} total width and {@code radius} reach in front. */
    public static boolean inArc(double yawDeg, double dx, double dz, double radius, double arcDeg) {
        double dist = Math.hypot(dx, dz);
        if (dist > radius + BODY) {
            return false;
        }
        if (dist < 0.6) {
            return true;
        }
        return GuardArc.angleOff(yawDeg, dx, dz) <= arcDeg / 2;
    }
}
