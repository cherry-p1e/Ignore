package violetarchive.bound;

/**
 * The Scribe's spacing: it keeps 8-12 blocks from its target, but retreats
 * at most a couple of blocks at a time; once that budget is spent it stands
 * and fights, helpless up close. Pure decision, unit tested.
 */
public final class KeepRange {
    public enum Move { RETREAT, APPROACH, HOLD }

    private KeepRange() {
    }

    /**
     * @param distance   horizontal distance to the target
     * @param min        closest comfortable distance
     * @param max        farthest comfortable distance
     * @param retreated  blocks already retreated since the target came close
     * @param maxRetreat retreat budget in blocks
     */
    public static Move decide(double distance, double min, double max, double retreated, double maxRetreat) {
        if (distance < min) {
            return retreated < maxRetreat ? Move.RETREAT : Move.HOLD;
        }
        if (distance > max) {
            return Move.APPROACH;
        }
        return Move.HOLD;
    }
}
