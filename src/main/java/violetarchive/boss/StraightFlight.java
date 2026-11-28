package violetarchive.boss;

import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

/**
 * A thrown block's path: a straight line from the release point towards the
 * aim point locked before release, at a fixed speed, up to a maximum range.
 * It never turns, so a sidestep always dodges it. Pure maths (Bukkit's
 * {@link Vector} and {@link BoundingBox} are plain value classes).
 */
public final class StraightFlight {
    private final Vector direction;
    private final double speed;
    private final double maxRange;
    private Vector position;
    private double travelled;

    /**
     * @param from     release point (block centre)
     * @param aim      locked aim point; if it equals {@code from} the block falls straight down
     * @param speed    blocks per tick, &gt; 0
     * @param maxRange blocks before the block gives up and crumbles
     */
    public StraightFlight(Vector from, Vector aim, double speed, double maxRange) {
        Vector d = aim.clone().subtract(from);
        this.direction = d.lengthSquared() < 1e-9 ? new Vector(0, -1, 0) : d.normalize();
        this.speed = speed;
        this.maxRange = maxRange;
        this.position = from.clone();
    }

    public Vector position() {
        return position.clone();
    }

    public Vector direction() {
        return direction.clone();
    }

    public double travelled() {
        return travelled;
    }

    /** Length of the next step (shorter than the speed only at the end of the range). */
    public double nextStepLength() {
        return Math.max(0, Math.min(speed, maxRange - travelled));
    }

    /** True once the full range is used up. */
    public boolean spent() {
        return travelled >= maxRange - 1e-9;
    }

    /** Where the next step would end. */
    public Vector peekNext() {
        return position.clone().add(direction.clone().multiply(nextStepLength()));
    }

    /** Moves one step. Returns the step length actually travelled. */
    public double advance() {
        double step = nextStepLength();
        position.add(direction.clone().multiply(step));
        travelled += step;
        return step;
    }

    /**
     * Whether a cube of half-size {@code margin} moving from {@code from} to
     * {@code to} touches {@code box} (the box is grown by the margin and the
     * centre's path is tested as a segment).
     */
    public static boolean sweptHit(BoundingBox box, Vector from, Vector to, double margin) {
        BoundingBox grown = box.clone().expand(margin);
        if (grown.contains(from) || grown.contains(to)) {
            return true;
        }
        Vector d = to.clone().subtract(from);
        double len = d.length();
        if (len < 1e-9) {
            return false;
        }
        return grown.rayTrace(from, d.multiply(1 / len), len) != null;
    }

    /** Shortest distance from {@code p} to the segment a-b. */
    public static double distanceToSegment(Vector p, Vector a, Vector b) {
        Vector ab = b.clone().subtract(a);
        double len2 = ab.lengthSquared();
        if (len2 < 1e-12) {
            return p.distance(a);
        }
        double t = Math.max(0, Math.min(1, p.clone().subtract(a).dot(ab) / len2));
        return p.distance(a.clone().add(ab.multiply(t)));
    }
}
