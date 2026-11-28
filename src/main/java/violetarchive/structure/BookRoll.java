package violetarchive.structure;

/**
 * Picks one of the three archive enchanted books by weight. Pure, unit tested.
 */
public final class BookRoll {
    /** The archive enchantments that can come out of a vault. */
    public enum Book { RATION, ANIMA, VINDICTA }

    private BookRoll() {
    }

    /**
     * {@code roll} is uniform in [0, 1). Returns null when every weight is zero.
     * Weights are relative (40/40/20 means 40 % Ration, 40 % Anima, 20 % Vindicta).
     */
    public static Book pick(double roll, int ration, int anima, int vindicta) {
        int total = Math.max(0, ration) + Math.max(0, anima) + Math.max(0, vindicta);
        if (total <= 0) {
            return null;
        }
        double point = Math.max(0, Math.min(0.999999999, roll)) * total;
        if (point < Math.max(0, ration)) {
            return Book.RATION;
        }
        if (point < Math.max(0, ration) + Math.max(0, anima)) {
            return Book.ANIMA;
        }
        return Book.VINDICTA;
    }
}
