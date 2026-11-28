package violetarchive.boss;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.logging.Logger;
import org.bukkit.Material;
import org.bukkit.block.TileState;
import violetarchive.core.Settings;

/**
 * Every Purpur Watcher balance number, read once on enable from the
 * {@code watcher:} config section. Health is not here: the structure module
 * owns it. Ranges keep the attacks inside the combat rules (telegraphs at
 * least 10 ticks, aim locks at least 5, thrown blocks no faster than 0.6 b/t).
 */
public record WatcherConfig(
        double activationRadius, double barRadius, int firstAttackDelay, int restTicks,
        double poiseMax, int poiseRegenDelay, double poiseRegenPerTick, double shatterPoise,
        int staggerTicks, double exposedMultiplier, double staggerMultiplier,
        double phaseTwoFraction, int phaseShiftTicks, double phaseShiftPush, double phaseShiftPushRadius,
        double leashRadius, int leashTicks,
        Hurl hurl, Slam slam, Wave wave, Set<Material> liftable) {

    /** Hurl: lift, aim, throw. */
    public record Hurl(int windupTicks, int aimLockTicks, int recoveryTicks, int volleyGapTicks,
                       int maxBlocksPhaseTwo, double damage, double speed, double maxRange,
                       double liftRadius, double minLiftDistance, double targetRange,
                       double hitMargin, double arrowShatterDistance, double riseHeight) {
    }

    /** Resonant Slam: shell shut, red marker, shockwave. */
    public record Slam(double triggerRadius, int triggerTicks, double radius, int windupTicks,
                       int exposedTicks, double damage, double knockback) {
    }

    /** Prism Wave: expanding ground ring (phase two). */
    public record Wave(int windupTicks, int recoveryTicks, double damage, double speed,
                       double maxRadius, double bandWidth, double height, double chance) {
    }

    /** Default whitelist: plain, full, non-tile blocks that look at home in an archive yard. */
    public static final List<String> DEFAULT_LIFTABLE = List.of(
            "END_STONE", "END_STONE_BRICKS", "PURPUR_BLOCK", "PURPUR_PILLAR",
            "STONE_BRICKS", "CRACKED_STONE_BRICKS", "MOSSY_STONE_BRICKS",
            "COBBLESTONE", "CALCITE", "AMETHYST_BLOCK");

    public static WatcherConfig load(Settings s, List<String> liftableNames, Logger logger) {
        Settings h = s.section("hurl");
        Settings sl = s.section("slam");
        Settings w = s.section("wave");
        Settings p = s.section("poise");
        Hurl hurl = new Hurl(
                h.integer("windup-ticks", 20, 12, 100),
                h.integer("aim-lock-ticks", 6, 5, 20),
                h.integer("recovery-ticks", 25, 15, 200),
                h.integer("volley-gap-ticks", 10, 10, 60),
                h.integer("max-blocks-phase-two", 3, 1, 4),
                h.num("damage", 5, 0, 40),
                h.num("speed", 0.5, 0.1, 0.6),
                h.num("max-range", 24, 4, 64),
                h.num("lift-radius", 6, 2, 10),
                h.num("min-lift-distance", 2, 0, 6),
                h.num("target-range", 20, 4, 48),
                h.num("hit-margin", 0.45, 0, 1),
                h.num("arrow-shatter-distance", 0.7, 0.2, 2),
                h.num("rise-height", 1.2, 0.5, 3));
        Slam slam = new Slam(
                sl.num("trigger-radius", 5, 1, 12),
                sl.integer("trigger-ticks", 60, 0, 400),
                sl.num("radius", 4, 1, 10),
                sl.integer("windup-ticks", 30, 20, 100),
                sl.integer("exposed-ticks", 50, 30, 200),
                sl.num("damage", 7, 0, 40),
                sl.num("knockback", 0.9, 0, 3));
        Wave wave = new Wave(
                w.integer("windup-ticks", 25, 20, 100),
                w.integer("recovery-ticks", 30, 15, 200),
                w.num("damage", 4, 0, 40),
                w.num("speed", 0.35, 0.05, 1),
                w.num("max-radius", 10, 2, 24),
                w.num("band-width", 0.6, 0.2, 2),
                w.num("height", 0.6, 0.2, 1.5),
                s.chance("wave.chance", 0.4));
        return new WatcherConfig(
                s.num("activation-radius", 32, 8, 96),
                s.num("bar-radius", 32, 8, 96),
                s.integer("first-attack-delay", 40, 0, 400),
                s.integer("rest-ticks", 30, 10, 200),
                p.num("max", 100, 1, 10000),
                p.integer("regen-delay", 80, 0, 2000),
                p.num("regen-per-tick", 2, 0, 100),
                p.num("shatter", 25, 0, 10000),
                s.integer("stagger-ticks", 60, 20, 200),
                s.num("exposed-multiplier", 1.5, 1, 5),
                s.num("stagger-multiplier", 1.75, 1, 5),
                s.num("phase-two-fraction", 0.5, 0.05, 0.95),
                s.integer("phase-shift-ticks", 40, 20, 200),
                s.num("phase-shift-push", 1.2, 0, 4),
                s.num("phase-shift-push-radius", 8, 1, 24),
                s.num("leash-radius", 40, 8, 128),
                s.integer("leash-ticks", 600, 20, 72000),
                hurl, slam, wave, materials(liftableNames, logger));
    }

    /** Resolves names; unknown names, non-blocks, tile entities and non-full blocks are refused with a warning. */
    static Set<Material> materials(List<String> names, Logger logger) {
        List<String> source = names == null || names.isEmpty() ? DEFAULT_LIFTABLE : names;
        Set<Material> out = EnumSet.noneOf(Material.class);
        for (String name : source) {
            Material m = Material.matchMaterial(name);
            if (m == null || !m.isBlock() || m.isAir()) {
                logger.warning("watcher.liftable: unknown block " + name + "; ignored");
                continue;
            }
            if (!m.isOccluding() || m.hasGravity() || m.createBlockData().createBlockState() instanceof TileState) {
                logger.warning("watcher.liftable: " + name + " is not a plain full block; ignored");
                continue;
            }
            out.add(m);
        }
        if (out.isEmpty()) {
            logger.warning("watcher.liftable is empty; the Watcher will not hurl blocks");
        }
        return out;
    }
}
