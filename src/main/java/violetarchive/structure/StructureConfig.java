package violetarchive.structure;

import violetarchive.core.Settings;

/**
 * Balance numbers for the archive structures, read once from the
 * {@code structure:} section of {@code config.yml}. A bad value logs a warning
 * and falls back to the default shown here.
 */
public record StructureConfig(
        double watcherHealth,
        double sentryHealth,
        int watcherShardsMin,
        int watcherShardsMax,
        int sentryShards,
        int rationWeight,
        int animaWeight,
        int vindictaWeight,
        double towerVindictaChance,
        double endCityBookChance,
        double sealGlowRange,
        double songRange,
        int songInterval) {

    /** The values used when the config has no {@code structure:} section. */
    public static StructureConfig defaults() {
        return new StructureConfig(80, 40, 2, 3, 1, 40, 40, 20, 0.25, 0.06, 8, 48, 40);
    }

    public static StructureConfig read(Settings s) {
        StructureConfig d = defaults();
        int shardsMin = s.integer("watcher-shards-min", d.watcherShardsMin, 0, 64);
        int shardsMax = s.integer("watcher-shards-max", d.watcherShardsMax, 0, 64);
        return new StructureConfig(
                s.num("watcher-health", d.watcherHealth, 1, 1024),
                s.num("sentry-health", d.sentryHealth, 1, 1024),
                Math.min(shardsMin, shardsMax),
                Math.max(shardsMin, shardsMax),
                s.integer("sentry-shards", d.sentryShards, 0, 64),
                s.integer("vault-book-weights.ration", d.rationWeight, 0, 1000),
                s.integer("vault-book-weights.anima", d.animaWeight, 0, 1000),
                s.integer("vault-book-weights.vindicta", d.vindictaWeight, 0, 1000),
                s.chance("tower-vindicta-chance", d.towerVindictaChance),
                s.chance("end-city-book-chance", d.endCityBookChance),
                s.num("seal-glow-range", d.sealGlowRange, 0, 64),
                s.num("key-song-range", d.songRange, 1, 256),
                s.integer("key-song-interval", d.songInterval, 10, 1200));
    }
}
