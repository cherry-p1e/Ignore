package violetarchive.enchant;

/**
 * Where a placed Anima box steps next, free of server types.
 *
 * <p>The box follows while its owner's eyes are within the follow distance
 * of the box centre and farther than the minimum distance. It steps one
 * block along the axis where the owner is farther away, trying level ground,
 * then one block up, then one block down; if the main axis is blocked and the
 * owner is also at least half a block off on the other axis, it tries that
 * axis the same way.
 */
public final class AnimaStep {
    /** Answers whether the box may move by this offset (destination free, ground below). */
    @FunctionalInterface
    public interface Probe {
        boolean canEnter(int dx, int dy, int dz);
    }

    private static final int[] HEIGHTS = {0, 1, -1};

    private AnimaStep() {
    }

    public static boolean shouldFollow(double eyeDistance, double followDistance, double minDistance) {
        return eyeDistance <= followDistance && eyeDistance > minDistance;
    }

    /**
     * @param dx owner x minus box-centre x
     * @param dz owner z minus box-centre z
     * @return {dx, dy, dz} of the step, or null when every option is blocked
     */
    public static int[] choose(double dx, double dz, Probe probe) {
        boolean xFirst = Math.abs(dx) >= Math.abs(dz);
        int[] first = xFirst ? new int[] {sign(dx), 0} : new int[] {0, sign(dz)};
        int[] step = tryAxis(first[0], first[1], probe);
        if (step != null) {
            return step;
        }
        double minor = xFirst ? dz : dx;
        if (Math.abs(minor) < 0.5) {
            return null;
        }
        int[] second = xFirst ? new int[] {0, sign(dz)} : new int[] {sign(dx), 0};
        return tryAxis(second[0], second[1], probe);
    }

    private static int[] tryAxis(int sx, int sz, AnimaStep.Probe probe) {
        if (sx == 0 && sz == 0) {
            return null;
        }
        for (int dy : HEIGHTS) {
            if (probe.canEnter(sx, dy, sz)) {
                return new int[] {sx, dy, sz};
            }
        }
        return null;
    }

    private static int sign(double value) {
        return value >= 0 ? 1 : -1;
    }
}
