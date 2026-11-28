package violetarchive.enchant;

import java.util.function.Predicate;

/**
 * Quarter-turns of a shulker lid as it rolls along one horizontal direction.
 */
public enum AnimaRoll {
    UP,
    DOWN,
    NORTH,
    SOUTH,
    EAST,
    WEST;

    public static AnimaRoll next(AnimaRoll travel, AnimaRoll current) {
        AnimaRoll[] cycle = switch (travel) {
            case EAST -> new AnimaRoll[] {UP, EAST, DOWN, WEST};
            case WEST -> new AnimaRoll[] {UP, WEST, DOWN, EAST};
            case SOUTH -> new AnimaRoll[] {UP, SOUTH, DOWN, NORTH};
            case NORTH -> new AnimaRoll[] {UP, NORTH, DOWN, SOUTH};
            case UP, DOWN -> null;
        };
        if (cycle == null) {
            return UP;
        }
        for (int index = 0; index < cycle.length; index++) {
            if (cycle[index] == current) {
                return cycle[(index + 1) % cycle.length];
            }
        }
        return UP;
    }

    /**
     * The next quarter-turn whose lid side is free ({@code free}), going on round the
     * cycle when the plain next one is blocked; UP when none is. A shulker box only
     * opens when the half block in front of its lid is empty, and a rolling box
     * always has ground below, so the plain cycle would leave it lid-down (and
     * unopenable) after every second step.
     */
    public static AnimaRoll nextOpen(AnimaRoll travel, AnimaRoll current, Predicate<AnimaRoll> free) {
        AnimaRoll candidate = next(travel, current);
        for (int i = 0; i < 4; i++) {
            if (free.test(candidate)) {
                return candidate;
            }
            candidate = next(travel, candidate);
        }
        return UP;
    }
}
