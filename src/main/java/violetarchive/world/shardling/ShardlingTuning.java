package violetarchive.world.shardling;

import violetarchive.core.Settings;

/**
 * Balance numbers for Shardlings and waking the grove, read from
 * {@code world.shardling} in config.yml. Wind-up timings are clamped to the
 * fairness floors from the design (wind-up at least 12 ticks, aim lock at
 * least 5 ticks, recovery at least 15 ticks).
 */
public record ShardlingTuning(
        double wakeChance, int wakeCooldownTicks, int wakeRadius, int humTicks,
        int minCount, int maxCount,
        double health, double damage,
        int windupTicks, int lockTicks, int activeTicks, int recoveryTicks,
        double lungeRange, double lungeSpeed, double chaseSpeed,
        double circleMin, double circleMax,
        int maxLunging, int telegraphGapTicks,
        double poise, int poiseRegenDelay, double poiseRegen, int staggerTicks,
        double shardDropChance, double leashRadius, int leashTicks) {

    public static ShardlingTuning from(Settings s) {
        int min = s.integer("min-count", 2, 1, 8);
        int max = s.integer("max-count", 4, 1, 8);
        double circleMin = s.num("circle-min", 3, 1.5, 10);
        double circleMax = s.num("circle-max", 5, 1.5, 12);
        return new ShardlingTuning(
                s.chance("wake-chance", 0.20),
                s.integer("wake-cooldown-ticks", 600, 0, 72000),
                s.integer("wake-radius", 6, 1, 12),
                s.integer("hum-ticks", 20, 10, 100),
                min, Math.max(min, max),
                s.num("health", 6, 1, 100),
                s.num("damage", 2, 0, 20),
                s.integer("windup-ticks", 12, 12, 60),
                s.integer("lock-ticks", 5, 5, 20),
                s.integer("active-ticks", 6, 2, 20),
                s.integer("recovery-ticks", 20, 15, 80),
                s.num("lunge-range", 3.5, 1.5, 8),
                s.num("lunge-speed", 0.55, 0.1, 1.5),
                s.num("chase-speed", 1.2, 0.5, 2.5),
                circleMin, Math.max(circleMin, circleMax),
                s.integer("max-lunging", 2, 1, 4),
                s.integer("telegraph-gap-ticks", 10, 10, 100),
                s.num("poise", 12, 1, 200),
                s.integer("poise-regen-delay", 60, 0, 1200),
                s.num("poise-regen", 0.5, 0, 50),
                s.integer("stagger-ticks", 20, 10, 100),
                s.chance("shard-drop-chance", 0.5),
                s.num("leash-radius", 48, 8, 128),
                s.integer("leash-seconds", 60, 5, 600) * 20);
    }
}
