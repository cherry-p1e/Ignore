package violetarchive.bound;

/**
 * What a hit does to a player's raised shield, matching
 * {@link violetarchive.combat.CombatDamage}: an unblockable hit knocks any
 * raised shield down and lands; a blockable hit is stopped by a shield that
 * faces it. Pure decision, unit tested.
 */
public final class ShieldRule {
    public enum Outcome {
        /** No shield involved: full damage. */
        HIT,
        /** The raised shield faces the hit and stops it. */
        BLOCKED,
        /** The shield is knocked down (cooldown, break sound) and the hit lands. */
        BROKEN
    }

    private ShieldRule() {
    }

    public static Outcome outcome(boolean blockable, boolean shieldRaised, boolean shieldFaces) {
        if (!shieldRaised) {
            return Outcome.HIT;
        }
        if (!blockable) {
            return Outcome.BROKEN;
        }
        return shieldFaces ? Outcome.BLOCKED : Outcome.HIT;
    }
}
