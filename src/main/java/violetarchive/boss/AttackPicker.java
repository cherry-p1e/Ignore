package violetarchive.boss;

import java.util.List;

/**
 * Pure attack choice for the Watcher, kept free of Bukkit so it can be unit
 * tested. Position comes first, then the choice:
 *
 * <ul>
 *   <li>a player who stayed within the slam trigger radius long enough gets the slam;</li>
 *   <li>otherwise a hurl if a block can be lifted and the target is in throwing range;</li>
 *   <li>in phase two the Prism Wave competes with the hurl when the target is inside its reach;</li>
 *   <li>a player hugging the shell with nothing liftable around still gets the slam;</li>
 *   <li>no attack is chosen a third time in a row; if that leaves nothing, the
 *       result is {@code null} and the brain takes a longer pause.</li>
 * </ul>
 */
public final class AttackPicker {
    /** Tunable distances and chances (from config). */
    public record Rules(double hurlRange, double slamTriggerRadius, int slamTriggerTicks,
                        double waveReach, double waveChance) {
    }

    /**
     * What the brain sees right now.
     *
     * @param phase          1 or 2
     * @param targetDistance distance to the nearest target, blocks
     * @param closeTicks     how long some target has stayed within the slam trigger radius
     * @param canLift        at least one block can be lifted
     * @param recent         previous attacks, most recent first
     */
    public record Situation(int phase, double targetDistance, int closeTicks, boolean canLift,
                            List<AttackKind> recent) {
    }

    private AttackPicker() {
    }

    /** True when the last two attacks were both {@code kind}. */
    public static boolean repeatBlocked(List<AttackKind> recent, AttackKind kind) {
        return recent.size() >= 2 && recent.get(0) == kind && recent.get(1) == kind;
    }

    /**
     * @param roll a uniform random number in [0, 1), only used to choose between hurl and wave
     * @return the attack to start, or {@code null} to pause
     */
    public static AttackKind pick(Situation s, Rules r, double roll) {
        List<AttackKind> recent = s.recent();
        boolean close = s.targetDistance() <= r.slamTriggerRadius();
        if (close && s.closeTicks() >= r.slamTriggerTicks() && !repeatBlocked(recent, AttackKind.SLAM)) {
            return AttackKind.SLAM;
        }
        boolean hurl = s.canLift() && s.targetDistance() <= r.hurlRange() && !repeatBlocked(recent, AttackKind.HURL);
        boolean wave = s.phase() >= 2 && s.targetDistance() <= r.waveReach() && !repeatBlocked(recent, AttackKind.WAVE);
        if (hurl && wave) {
            return roll < r.waveChance() ? AttackKind.WAVE : AttackKind.HURL;
        }
        if (hurl) {
            return AttackKind.HURL;
        }
        if (wave) {
            return AttackKind.WAVE;
        }
        if (close && !repeatBlocked(recent, AttackKind.SLAM)) {
            return AttackKind.SLAM;
        }
        return null;
    }
}
