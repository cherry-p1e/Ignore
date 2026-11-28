package violetarchive.core;

/** Tick-clock helpers shared by the brains. */
public final class Ticks {
    /**
     * "Never happened" for a last-event tick. {@code now - NEVER} stays a huge positive
     * number; {@link Long#MIN_VALUE} would overflow to a negative one and make
     * {@code now - last < cooldown} true forever, so the event could never happen.
     */
    public static final long NEVER = Long.MIN_VALUE / 4;

    private Ticks() {
    }
}
