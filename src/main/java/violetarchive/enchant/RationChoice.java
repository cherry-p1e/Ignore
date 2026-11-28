package violetarchive.enchant;

import java.util.List;

/**
 * Picks the one food a Ration box feeds its carrier, free of server types.
 *
 * <ul>
 *   <li>Harmful food (any chance of a harmful effect, random teleport,
 *       suspicious stew) is never eaten.</li>
 *   <li>Remedies (food that grants status effects, i.e. golden apples) are
 *       kept for low health: then the weakest remedy is eaten even at full
 *       hunger, and otherwise never.</li>
 *   <li>No waste: ordinary food is eaten only when the missing hunger is at
 *       least its nutrition. The biggest such food wins, ties go to the
 *       higher saturation.</li>
 *   <li>Starving (food level at or below the threshold): if nothing fits
 *       without waste, the food with the least overflow is eaten anyway.</li>
 * </ul>
 */
public final class RationChoice {
    public static final int FULL = 20;

    /** One candidate. {@code potency} only ranks remedies (weaker first). */
    public record Food(int nutrition, float saturation, boolean harmful, boolean remedy, double potency) {
        public static Food plain(int nutrition, float saturation) {
            return new Food(nutrition, saturation, false, false, 0);
        }
    }

    private RationChoice() {
    }

    /** Index into {@code foods}, or -1 to eat nothing. */
    public static int choose(int foodLevel, boolean lowHealth, int starvingLevel, List<Food> foods) {
        if (lowHealth) {
            int remedy = weakestRemedy(foods);
            if (remedy >= 0) {
                return remedy;
            }
        }
        int gap = FULL - foodLevel;
        if (gap <= 0) {
            return -1;
        }
        int best = -1;
        for (int index = 0; index < foods.size(); index++) {
            Food food = foods.get(index);
            if (!ordinary(food) || food.nutrition() > gap) {
                continue;
            }
            if (best < 0 || better(food, foods.get(best))) {
                best = index;
            }
        }
        if (best >= 0 || foodLevel > starvingLevel) {
            return best;
        }
        int bestOverflow = Integer.MAX_VALUE;
        for (int index = 0; index < foods.size(); index++) {
            Food food = foods.get(index);
            if (!ordinary(food)) {
                continue;
            }
            int overflow = food.nutrition() - gap;
            if (overflow < bestOverflow
                    || (overflow == bestOverflow && food.saturation() > foods.get(best).saturation())) {
                best = index;
                bestOverflow = overflow;
            }
        }
        return best;
    }

    private static boolean ordinary(Food food) {
        return !food.harmful() && !food.remedy() && food.nutrition() > 0;
    }

    private static boolean better(Food candidate, Food current) {
        if (candidate.nutrition() != current.nutrition()) {
            return candidate.nutrition() > current.nutrition();
        }
        return candidate.saturation() > current.saturation();
    }

    private static int weakestRemedy(List<Food> foods) {
        int best = -1;
        for (int index = 0; index < foods.size(); index++) {
            Food food = foods.get(index);
            if (!food.remedy() || food.harmful()) {
                continue;
            }
            if (best < 0 || food.potency() < foods.get(best).potency()) {
                best = index;
            }
        }
        return best;
    }
}
