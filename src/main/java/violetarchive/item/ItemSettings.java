package violetarchive.item;

import org.bukkit.configuration.file.FileConfiguration;
import violetarchive.core.Settings;

/**
 * Every balance number of the item module, read once on enable from the
 * {@code items:} section of {@code config.yml}. {@link #DEFAULTS} holds the
 * shipped values so item factories also work before the module is enabled.
 */
public record ItemSettings(
        float blockDelaySeconds,
        int parryWindowTicks,
        int parryCooldownTicks,
        double parryKnockback,
        double reflectPoise,
        int rationIntervalTicks,
        double lowHealthFraction,
        int starvingFoodLevel,
        double followDistance,
        double minDistance,
        int stepIntervalTicks,
        int refuseIntervalTicks,
        double vindictaChance,
        int vindictaCooldownTicks,
        double vindictaDamage,
        int levitationTicks,
        int floatTicks) {

    public static final ItemSettings DEFAULTS = new ItemSettings(
            0.25f, 6, 30, 0.6, 40, 20, 0.4, 6, 8, 2.5, 10, 60, 0.2, 40, 6, 60, 60);

    private static volatile ItemSettings current = DEFAULTS;

    /** The values in force (the defaults until the module enables). */
    public static ItemSettings current() {
        return current;
    }

    static void use(ItemSettings settings) {
        current = settings;
    }

    /**
     * Reads the section. The follow distance also honours the old top-level
     * {@code anima.follow-distance} key when the config file sets it and does
     * not set {@code items.anima.follow-distance}.
     */
    public static ItemSettings read(Settings root, FileConfiguration file) {
        Settings items = root.section("items");
        Settings blade = items.section("blade");
        Settings ration = items.section("ration");
        Settings anima = items.section("anima");
        Settings vindicta = items.section("vindicta");
        Settings books = items.section("books");
        ItemSettings d = DEFAULTS;
        double follow;
        if (!file.contains("items.anima.follow-distance", true) && file.contains("anima.follow-distance", true)) {
            follow = root.section("anima").num("follow-distance", d.followDistance, 0.5, 64);
        } else {
            follow = anima.num("follow-distance", d.followDistance, 0.5, 64);
        }
        return new ItemSettings(
                (float) blade.num("block-delay-seconds", d.blockDelaySeconds, 0, 2),
                blade.integer("parry-window-ticks", d.parryWindowTicks, 0, 40),
                blade.integer("parry-cooldown-ticks", d.parryCooldownTicks, 0, 400),
                blade.num("parry-knockback", d.parryKnockback, 0, 3),
                blade.num("reflect-poise", d.reflectPoise, 0, 1000),
                ration.integer("interval-ticks", d.rationIntervalTicks, 1, 1200),
                ration.num("low-health-fraction", d.lowHealthFraction, 0, 1),
                ration.integer("starving-food-level", d.starvingFoodLevel, 0, 20),
                follow,
                anima.num("min-distance", d.minDistance, 0, 64),
                anima.integer("step-interval-ticks", d.stepIntervalTicks, 1, 200),
                anima.integer("refuse-interval-ticks", d.refuseIntervalTicks, 1, 6000),
                vindicta.chance("chance", d.vindictaChance),
                vindicta.integer("cooldown-ticks", d.vindictaCooldownTicks, 0, 6000),
                vindicta.num("bullet-damage", d.vindictaDamage, 0, 100),
                vindicta.integer("levitation-ticks", d.levitationTicks, 0, 1200),
                books.integer("float-ticks", d.floatTicks, 0, 1200));
    }
}
