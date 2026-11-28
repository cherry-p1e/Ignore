package violetarchive.item;

/**
 * The perfect-parry decision for the Watcher's Blade, free of server types.
 *
 * <p>The window is counted from the moment the blade is raised (right
 * click), so it also covers the short delay before vanilla blocking starts.
 * A hit that lands inside the window from the front is a parry; a later hit
 * from the front is an ordinary block, which vanilla reduces like a shield.
 */
public final class ParryWindow {
    public enum Outcome {
        /** Not blocking against this hit: vanilla damage. */
        NONE,
        /** Perfect parry: cancel the hit and punish the attacker. */
        PARRY,
        /** Late block: leave it to the vanilla blocking component. */
        BLOCK
    }

    private ParryWindow() {
    }

    /**
     * @param raised      the blade is the item being used (hand raised)
     * @param usedTicks   ticks since the blade was raised
     * @param windowTicks configured parry window
     * @param onCooldown  the blade is cooling down after an earlier parry
     * @param frontal     the hit comes from the front half
     */
    public static Outcome decide(boolean raised, int usedTicks, int windowTicks, boolean onCooldown, boolean frontal) {
        if (!raised || !frontal) {
            return Outcome.NONE;
        }
        if (!onCooldown && usedTicks >= 0 && usedTicks <= windowTicks) {
            return Outcome.PARRY;
        }
        return Outcome.BLOCK;
    }

    /**
     * True when the source lies within 90 degrees of where the player looks,
     * measured on the horizontal plane, like a shield. A source right on top
     * of the player counts as frontal.
     */
    public static boolean frontal(double lookX, double lookZ, double toSourceX, double toSourceZ) {
        double look = Math.hypot(lookX, lookZ);
        double to = Math.hypot(toSourceX, toSourceZ);
        if (to < 1.0E-4) {
            return true;
        }
        if (look < 1.0E-4) {
            // Looking straight up or down: a shield still covers the whole front.
            return true;
        }
        return (lookX * toSourceX + lookZ * toSourceZ) / (look * to) >= -1.0E-9;
    }
}
