package violetarchive.bound;

/**
 * Keeps a Bound near its home. Pure decision, unit tested.
 */
public final class Leash {
    /** What the brain should do about its home this step. */
    public enum Decision {
        /** Fight: a target is in reach and the Bound is inside the leash. */
        ENGAGE,
        /** Forget the target and walk home (left the leash, or the target is too far out). */
        DROP_AND_RETURN,
        /** No target, away from home: walk back. */
        RETURN,
        /** No target, at home: stand guard. */
        HOME
    }

    /** Extra blocks a target may stand beyond the leash before the Bound gives up on it. */
    public static final double TARGET_SLACK = 4;
    /** Within this distance of home the Bound counts as home. */
    public static final double HOME_RADIUS = 2;

    private Leash() {
    }

    /**
     * @param distFromHome       the Bound's distance from home
     * @param hasTarget          a target is set
     * @param targetDistFromHome the target's distance from home (ignored without a target)
     * @param radius             the leash radius
     */
    public static Decision decide(double distFromHome, boolean hasTarget, double targetDistFromHome, double radius) {
        if (distFromHome > radius) {
            return hasTarget ? Decision.DROP_AND_RETURN : Decision.RETURN;
        }
        if (hasTarget) {
            return targetDistFromHome > radius + TARGET_SLACK ? Decision.DROP_AND_RETURN : Decision.ENGAGE;
        }
        return distFromHome > HOME_RADIUS ? Decision.RETURN : Decision.HOME;
    }

    /** True when no player has been near for at least {@code resetTicks}: health starts to refill. */
    public static boolean shouldMend(long ticksSincePlayerNear, long resetTicks) {
        return ticksSincePlayerNear >= resetTicks;
    }
}
