package violetarchive.bound;

/**
 * The Archive Custodian's three attacks. Blockable attacks show white dust and
 * a click; the Overhead Cleave shows red dust and a low hum, ignores shields
 * and knocks a raised shield down.
 */
public enum CustodianAttack {
    /** Short lunge behind the shield: a narrow line in front. */
    BASH(true),
    /** Wide horizontal arc: the answer to a player circling it. */
    SWEEP(true),
    /** Overhead axe blow along a narrow line: the answer to a player hiding behind a shield. */
    CLEAVE(false);

    private final boolean blockable;

    CustodianAttack(boolean blockable) {
        this.blockable = blockable;
    }

    public boolean blockable() {
        return blockable;
    }
}
