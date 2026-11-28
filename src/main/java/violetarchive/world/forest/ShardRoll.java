package violetarchive.world.forest;

import java.util.function.DoubleSupplier;

/**
 * How many Resonant Shards one broken crystal gives. A full cluster rolls
 * {@code clusterChance}, a large bud {@code largeBudChance}; if that hits, each
 * Fortune level adds one more shard with {@code fortuneExtraChance}.
 * Silk Touch gives none (the crystal itself drops instead).
 */
public record ShardRoll(double clusterChance, double largeBudChance, double fortuneExtraChance, int maxFortune) {

    /** @param random uniform 0..1 values; one is used for the base roll and one per Fortune level */
    public int roll(boolean cluster, int fortune, boolean silkTouch, DoubleSupplier random) {
        if (silkTouch) {
            return 0;
        }
        double base = cluster ? clusterChance : largeBudChance;
        if (random.getAsDouble() >= base) {
            return 0;
        }
        int count = 1;
        int levels = Math.max(0, Math.min(fortune, maxFortune));
        for (int i = 0; i < levels; i++) {
            if (random.getAsDouble() < fortuneExtraChance) {
                count++;
            }
        }
        return count;
    }
}
