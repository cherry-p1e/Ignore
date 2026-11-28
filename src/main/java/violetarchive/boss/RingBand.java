package violetarchive.boss;

/**
 * Hit test for the Prism Wave: a ring that expands along the ground. A
 * target is hit when it stands on the ground, its feet are below the top of
 * the ring, and the ring's band swept over its horizontal distance this tick.
 * Jumping over the ring is the intended answer. Pure maths.
 */
public final class RingBand {
    private RingBand() {
    }

    /**
     * @param previousRadius ring radius last tick
     * @param radius         ring radius this tick
     * @param halfBand       half of the band's width
     * @param distance       horizontal distance from the ring centre to the target
     * @param feetY          target's feet height
     * @param groundY        the ring's base height
     * @param height         the ring's height above the ground
     * @param onGround       whether the target stands on the ground
     */
    public static boolean hits(double previousRadius, double radius, double halfBand, double distance,
                               double feetY, double groundY, double height, boolean onGround) {
        if (!onGround) {
            return false;
        }
        if (feetY >= groundY + height || feetY < groundY - 1.0) {
            return false;
        }
        double inner = Math.min(previousRadius, radius) - halfBand;
        double outer = Math.max(previousRadius, radius) + halfBand;
        return distance >= inner && distance <= outer;
    }
}
