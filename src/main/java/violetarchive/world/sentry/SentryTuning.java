package violetarchive.world.sentry;

import violetarchive.core.Settings;

/**
 * Balance numbers for the Archive Sentry, read from {@code world.sentry}.
 * The telegraph is clamped to at least 20 ticks and the aim lock to 5.
 */
public record SentryTuning(
        double range, int telegraphTicks, int lockTicks, int windowTicks, int cooldownTicks,
        int levitationTicks, double poise, int poiseRegenDelay, double poiseRegen, int staggerTicks,
        double reflectPoise, double reflectDamage, int exposedTicks, double exposedMultiplier,
        double teleportRadius) {

    public static SentryTuning from(Settings s) {
        return new SentryTuning(
                s.num("range", 16, 4, 48),
                s.integer("telegraph-ticks", 20, 20, 80),
                s.integer("lock-ticks", 6, 5, 20),
                s.integer("window-ticks", 30, 15, 120),
                s.integer("cooldown-ticks", 20, 0, 400),
                s.integer("levitation-ticks", 60, 0, 400),
                s.num("poise", 60, 1, 500),
                s.integer("poise-regen-delay", 80, 0, 1200),
                s.num("poise-regen", 1, 0, 50),
                s.integer("stagger-ticks", 60, 10, 200),
                s.num("reflect-poise", 40, 0, 500),
                s.num("reflect-damage", 4, 0, 40),
                s.integer("exposed-ticks", 40, 10, 200),
                s.num("exposed-multiplier", 1.5, 1, 4),
                s.num("teleport-radius", 10, 1, 64));
    }
}
