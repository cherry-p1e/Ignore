package violetarchive.bound;

import java.util.List;

/**
 * Chooses the Scribe's next spell. Nothing is cast without line of sight.
 * Summon when it has no Pages left and the summon is ready; Binding when it
 * is ready and the target is within range (half the time, or always after
 * two bolts in a row); otherwise an Ink Bolt. Bolts and Binding need the
 * shared ranged token. No spell is chosen a third time in a row while
 * another is possible. Pure decision, unit tested.
 */
public final class ScribePicker {
    private ScribePicker() {
    }

    /**
     * @param sight        the Scribe sees its target
     * @param distance     distance to the target
     * @param bindingRange maximum distance for the Binding Script
     * @param pagesAlive   this Scribe's live Pages
     * @param summonReady  the summon cooldown has passed
     * @param bindingReady the binding cooldown has passed
     * @param rangedToken  a ranged token is free (or held) for this target
     * @param recent       last spells, newest first
     * @param roll         random number in [0, 1)
     */
    public static ScribeAttack pick(boolean sight, double distance, double bindingRange, int pagesAlive,
                                    boolean summonReady, boolean bindingReady, boolean rangedToken,
                                    List<ScribeAttack> recent, double roll) {
        if (!sight) {
            return null;
        }
        if (summonReady && pagesAlive == 0 && !repeatsThrice(ScribeAttack.SUMMON, recent)) {
            return ScribeAttack.SUMMON;
        }
        if (!rangedToken) {
            return null;
        }
        boolean bindingOk = bindingReady && distance <= bindingRange && !repeatsThrice(ScribeAttack.BINDING, recent);
        boolean boltsRepeat = repeatsThrice(ScribeAttack.BOLT, recent);
        if (bindingOk && (roll < 0.5 || boltsRepeat)) {
            return ScribeAttack.BINDING;
        }
        return ScribeAttack.BOLT;
    }

    static boolean repeatsThrice(ScribeAttack attack, List<ScribeAttack> recent) {
        return recent != null && recent.size() >= 2 && recent.get(0) == attack && recent.get(1) == attack;
    }
}
