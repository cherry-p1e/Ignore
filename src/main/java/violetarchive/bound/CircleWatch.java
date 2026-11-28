package violetarchive.bound;

/**
 * Notices a target running in circles round its attacker: each step adds the
 * change of bearing (degrees) to a decaying sum. A steady orbit of about
 * 3 degrees per tick or more crosses the threshold. Pure, unit tested.
 */
public final class CircleWatch {
    private static final double DECAY = 0.95;
    private final double threshold;
    private double sum;
    private double lastBearing = Double.NaN;

    public CircleWatch(double threshold) {
        this.threshold = threshold;
    }

    /** Feed the bearing (degrees) from attacker to target; returns whether the target is circling. */
    public boolean update(double bearingDeg) {
        if (!Double.isNaN(lastBearing)) {
            sum = sum * DECAY + GuardArc.yawDelta(bearingDeg, lastBearing);
        }
        lastBearing = bearingDeg;
        return circling();
    }

    public boolean circling() {
        return sum >= threshold;
    }

    public void reset() {
        sum = 0;
        lastBearing = Double.NaN;
    }
}
