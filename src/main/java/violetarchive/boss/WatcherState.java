package violetarchive.boss;

/**
 * The Watcher brain's states. A watcher with no player nearby and nothing to
 * clean up is {@link #DORMANT} and costs nothing.
 */
public enum WatcherState {
    /** Not ticked: no player within the activation radius and nothing to restore. */
    DORMANT,
    /** Between attacks: shell slightly open, choosing the next attack. */
    IDLE,
    /** Telegraph: shell closed, the attack's warning plays. */
    WINDUP,
    /** The attack's damage frames (thrown blocks in flight, shockwave, expanding ring). */
    ACTIVE,
    /** Short punish window after a hurl or a wave: shell half open. */
    RECOVERY,
    /** Long punish window after the slam: shell wide open, extra damage taken. */
    EXPOSED,
    /** Poise broken or parried: shell wide open, even more damage taken, no attacks. */
    STAGGER,
    /** The 50% transition: invulnerable, pushes players back, unlocks phase two. */
    PHASE_SHIFT
}
