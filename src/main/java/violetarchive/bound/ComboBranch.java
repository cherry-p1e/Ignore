package violetarchive.bound;

/**
 * What follows a Custodian attack. In rage the Cleave becomes a two-hit
 * combo: the first cleave branches into a second one (the shield stays low,
 * the visible tell), and the second ends in a long "winded" window. Pure
 * decision, unit tested.
 */
public final class ComboBranch {
    public enum Next {
        /** Ordinary recovery (punish window), token released. */
        RECOVER,
        /** A second cleave with its own wind-up; the token is kept. */
        NEXT_CLEAVE,
        /** Winded after the combo: the long punish window. */
        WINDED
    }

    private ComboBranch() {
    }

    /**
     * @param attack     the attack that just finished
     * @param raged      the Custodian is in rage
     * @param comboIndex 0 for the first hit of a string, 1 for the second
     */
    public static Next after(CustodianAttack attack, boolean raged, int comboIndex) {
        if (attack != CustodianAttack.CLEAVE || !raged) {
            return Next.RECOVER;
        }
        return comboIndex == 0 ? Next.NEXT_CLEAVE : Next.WINDED;
    }
}
