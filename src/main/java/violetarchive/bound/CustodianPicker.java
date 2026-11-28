package violetarchive.bound;

import java.util.ArrayList;
import java.util.List;

/**
 * Chooses the Custodian's next attack from where the target stands. Position
 * comes first, then the choice: out of reach nothing is chosen (it walks in),
 * a target to the side or circling gets the Sweep, a target hiding behind a
 * raised shield gets the Cleave, a target close in front most often gets the
 * Bash. No attack is chosen a third time in a row. Free of server types so it
 * can be unit tested.
 */
public final class CustodianPicker {
    /** Angle (degrees off the Custodian's facing) beyond which the target counts as "to the side". */
    public static final double SIDE_ANGLE = 50;

    private final double bashReach;
    private final double sweepRadius;
    private final double cleaveReach;

    public CustodianPicker(double bashReach, double sweepRadius, double cleaveReach) {
        this.bashReach = bashReach;
        this.sweepRadius = sweepRadius;
        this.cleaveReach = cleaveReach;
    }

    /**
     * @param distance  horizontal distance to the target
     * @param angleDeg  absolute angle between the Custodian's facing and the target, 0..180
     * @param circling  the target has been running round the Custodian
     * @param turtling  the target has held a raised shield for a while
     * @param recent    the last attacks, newest first (only the first two matter)
     * @param roll      a random number in [0, 1)
     * @return the attack to start, or null when nothing is in reach (or everything would repeat)
     */
    public CustodianAttack pick(double distance, double angleDeg, boolean circling, boolean turtling,
                                List<CustodianAttack> recent, double roll) {
        if (distance > Math.max(bashReach, Math.max(sweepRadius, cleaveReach))) {
            return null;
        }
        List<CustodianAttack> order = new ArrayList<>(3);
        if (turtling) {
            order.add(CustodianAttack.CLEAVE);
        }
        if (circling || angleDeg > SIDE_ANGLE) {
            order.add(CustodianAttack.SWEEP);
        }
        if (distance <= bashReach) {
            if (roll < 0.5) {
                order.addAll(List.of(CustodianAttack.BASH, CustodianAttack.SWEEP, CustodianAttack.CLEAVE));
            } else if (roll < 0.8) {
                order.addAll(List.of(CustodianAttack.SWEEP, CustodianAttack.BASH, CustodianAttack.CLEAVE));
            } else {
                order.addAll(List.of(CustodianAttack.CLEAVE, CustodianAttack.BASH, CustodianAttack.SWEEP));
            }
        } else if (roll < 0.5) {
            order.addAll(List.of(CustodianAttack.SWEEP, CustodianAttack.CLEAVE));
        } else {
            order.addAll(List.of(CustodianAttack.CLEAVE, CustodianAttack.SWEEP));
        }
        for (CustodianAttack attack : order) {
            if (inReach(attack, distance) && !wouldRepeatThrice(attack, recent)) {
                return attack;
            }
        }
        return null;
    }

    public boolean inReach(CustodianAttack attack, double distance) {
        return switch (attack) {
            case BASH -> distance <= bashReach;
            case SWEEP -> distance <= sweepRadius;
            case CLEAVE -> distance <= cleaveReach;
        };
    }

    /** True when the last two attacks were both {@code attack}. */
    public static boolean wouldRepeatThrice(CustodianAttack attack, List<CustodianAttack> recent) {
        return recent != null && recent.size() >= 2 && recent.get(0) == attack && recent.get(1) == attack;
    }
}
