package violetarchive.bound;

import violetarchive.core.Settings;

/**
 * Balance numbers for the Bound, read from {@code bound} in config.yml.
 * Wind-ups are clamped to the fairness floors of the design: light attacks
 * at least 12 ticks, heavy at least 20, facing/aim locks at least 5 ticks,
 * punish windows at least 15 ticks.
 */
public record BoundTuning(
        double leashRadius, double resetRadius, int resetTicks, double resetHealPerSecond,
        double aggroRange, double dropRange, int meleeTokens, int telegraphGapTicks,
        Custodian custodian, Scribe scribe, Page page) {

    /** Numbers for the Archive Custodian. */
    public record Custodian(
            double health, double scale, double knockbackResistance, double chaseSpeed,
            double guardArc, double guardPoise, double poise, int poiseRegenDelay, double poiseRegen,
            int staggerTicks, double staggerMultiplier,
            double rageFraction, double rageScaleBonus, int windedTicks,
            double circleMin, double circleMax, double escortDistance, double escortRange,
            int bashWindup, int bashLock, int bashRecovery, double bashDamage, double bashKnockback,
            double bashReach, double bashWidth,
            int sweepWindup, int sweepLock, int sweepRecovery, double sweepDamage, double sweepRadius,
            double sweepArc,
            int cleaveWindup, int cleaveLock, int cleaveRecovery, int comboWindup, double cleaveDamage,
            double cleaveLength, double cleaveWidth,
            int nuggetsMin, int nuggetsMax, double ingotChance, double shardChance, double aegisChance,
            double aegisKnockback) {

        static Custodian from(Settings s) {
            Settings bash = s.section("bash");
            Settings sweep = s.section("sweep");
            Settings cleave = s.section("cleave");
            Settings loot = s.section("loot");
            double circleMin = s.num("circle-min", 4, 2, 10);
            int nMin = loot.integer("nuggets-min", 3, 0, 32);
            return new Custodian(
                    s.num("health", 40, 1, 1000),
                    s.num("scale", 1.1, 0.5, 2),
                    s.num("knockback-resistance", 0.3, 0, 1),
                    s.num("chase-speed", 1.0, 0.3, 2.5),
                    s.num("guard-arc", 100, 10, 360),
                    s.num("guard-poise", 5, 0, 100),
                    s.num("poise", 70, 1, 1000),
                    s.integer("poise-regen-delay", 80, 0, 1200),
                    s.num("poise-regen", 1, 0, 50),
                    s.integer("stagger-ticks", 50, 20, 200),
                    s.num("stagger-multiplier", 1.5, 1, 4),
                    s.num("rage-fraction", 0.4, 0, 1),
                    s.num("rage-scale-bonus", 0.1, 0, 1),
                    s.integer("winded-ticks", 40, 30, 200),
                    circleMin, Math.max(circleMin, s.num("circle-max", 6, 2, 12)),
                    s.num("escort-distance", 2, 0.5, 6),
                    s.num("escort-range", 16, 2, 48),
                    bash.integer("windup-ticks", 12, 12, 60),
                    bash.integer("lock-ticks", 5, 5, 20),
                    bash.integer("recovery-ticks", 15, 15, 80),
                    bash.num("damage", 4, 0, 100),
                    bash.num("knockback", 0.8, 0, 3),
                    bash.num("reach", 2.5, 1, 5),
                    bash.num("width", 1.2, 0.4, 3),
                    sweep.integer("windup-ticks", 18, 12, 60),
                    sweep.integer("lock-ticks", 6, 5, 20),
                    sweep.integer("recovery-ticks", 20, 15, 80),
                    sweep.num("damage", 5, 0, 100),
                    sweep.num("radius", 3, 1, 6),
                    sweep.num("arc", 120, 30, 360),
                    cleave.integer("windup-ticks", 24, 20, 80),
                    cleave.integer("lock-ticks", 6, 5, 20),
                    cleave.integer("recovery-ticks", 35, 30, 120),
                    cleave.integer("combo-windup-ticks", 16, 12, 60),
                    cleave.num("damage", 8, 0, 100),
                    cleave.num("length", 3.5, 1, 6),
                    cleave.num("width", 1, 0.4, 3),
                    nMin, Math.max(nMin, loot.integer("nuggets-max", 6, 0, 64)),
                    loot.chance("ingot-chance", 0.3),
                    loot.chance("shard-chance", 0.3),
                    loot.chance("aegis-chance", 0.08),
                    s.num("aegis-knockback", 0.9, 0, 3));
        }
    }

    /** Numbers for the Archive Scribe and its Ink Bolt. */
    public record Scribe(
            double health, double poise, int poiseRegenDelay, double poiseRegen, int staggerTicks,
            double staggerMultiplier, double keepMin, double keepMax, double maxRetreat, double moveSpeed,
            int restTicks,
            int boltWindup, int boltLock, int boltWindow, double boltDamage, double boltSpeed, double boltTurn,
            int boltSlownessTicks, int boltLifeTicks, double boltReflectSpeed, double boltReflectDamage,
            int bindingChannel, int bindingExhausted, double bindingDamage, int bindingSlownessTicks,
            double bindingRange, int bindingCooldown,
            int summonWindup, int summonWindow, int summonMin, int summonMax, int summonMaxAlive,
            int summonCooldown,
            double bookChance, double shardChance) {

        static Scribe from(Settings s) {
            Settings bolt = s.section("ink-bolt");
            Settings binding = s.section("binding");
            Settings summon = s.section("summon");
            Settings loot = s.section("loot");
            double keepMin = s.num("keep-min", 8, 2, 30);
            int sMin = summon.integer("min", 2, 1, 6);
            return new Scribe(
                    s.num("health", 24, 1, 1000),
                    s.num("poise", 25, 1, 1000),
                    s.integer("poise-regen-delay", 80, 0, 1200),
                    s.num("poise-regen", 0.5, 0, 50),
                    s.integer("stagger-ticks", 60, 20, 200),
                    s.num("stagger-multiplier", 1.5, 1, 4),
                    keepMin, Math.max(keepMin, s.num("keep-max", 12, 2, 40)),
                    s.num("max-retreat", 2, 0, 10),
                    s.num("move-speed", 0.9, 0.3, 2.5),
                    s.integer("rest-ticks", 20, 0, 200),
                    bolt.integer("windup-ticks", 16, 12, 60),
                    bolt.integer("lock-ticks", 6, 5, 20),
                    bolt.integer("window-ticks", 20, 15, 80),
                    bolt.num("damage", 4, 0, 100),
                    bolt.num("speed", 0.35, 0.1, 0.6),
                    bolt.num("turn-degrees", 4, 0, 10),
                    bolt.integer("slowness-ticks", 40, 0, 400),
                    bolt.integer("life-ticks", 100, 20, 400),
                    bolt.num("reflect-speed", 0.5, 0.1, 1.2),
                    bolt.num("reflect-damage", 4, 0, 100),
                    binding.integer("channel-ticks", 40, 20, 200),
                    binding.integer("exhausted-ticks", 40, 15, 200),
                    binding.num("damage", 5, 0, 100),
                    binding.integer("slowness-ticks", 30, 0, 400),
                    binding.num("range", 16, 4, 40),
                    binding.integer("cooldown-ticks", 200, 0, 2400),
                    summon.integer("windup-ticks", 30, 20, 100),
                    summon.integer("window-ticks", 30, 15, 100),
                    sMin, Math.max(sMin, summon.integer("max", 3, 1, 6)),
                    summon.integer("max-alive", 3, 1, 8),
                    summon.integer("cooldown-ticks", 400, 0, 6000),
                    loot.chance("book-chance", 0.15),
                    loot.chance("shard-chance", 0.5));
        }
    }

    /** Numbers for the Page minion. */
    public record Page(
            double health, double damage, int windupTicks, int lockTicks, int dashTicks, double dashSpeed,
            int recoveryTicks, int lifeTicks, double hoverRadius, double hoverSpeed, double attackRange,
            int staggerTicks) {

        static Page from(Settings s) {
            return new Page(
                    s.num("health", 4, 1, 100),
                    s.num("damage", 2, 0, 50),
                    s.integer("windup-ticks", 12, 12, 60),
                    s.integer("lock-ticks", 5, 5, 20),
                    s.integer("dash-ticks", 6, 2, 20),
                    s.num("dash-speed", 0.6, 0.1, 1.2),
                    s.integer("recovery-ticks", 15, 15, 80),
                    s.integer("life-ticks", 600, 40, 12000),
                    s.num("hover-radius", 3, 1, 8),
                    s.num("hover-speed", 0.3, 0.05, 0.8),
                    s.num("attack-range", 4, 1.5, 8),
                    s.integer("stagger-ticks", 20, 10, 100));
        }
    }

    public static BoundTuning from(Settings s) {
        int resetSeconds = s.integer("reset-seconds", 30, 1, 3600);
        return new BoundTuning(
                s.num("leash-radius", 16, 4, 64),
                s.num("reset-radius", 32, 8, 128),
                resetSeconds * 20,
                s.num("reset-heal-per-second", 2, 0.1, 100),
                s.num("aggro-range", 16, 4, 48),
                s.num("drop-range", 24, 8, 64),
                s.integer("melee-tokens", 2, 1, 4),
                s.integer("telegraph-gap-ticks", 10, 10, 100),
                Custodian.from(s.section("custodian")),
                Scribe.from(s.section("scribe")),
                Page.from(s.section("page")));
    }
}
