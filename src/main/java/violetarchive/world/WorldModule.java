package violetarchive.world;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.util.List;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.ShulkerBullet;
import org.bukkit.generator.BlockPopulator;
import violetarchive.VioletArchivePlugin;
import violetarchive.core.ArchiveModule;
import violetarchive.core.Settings;
import violetarchive.world.forest.AmethystForestPopulator;
import violetarchive.world.forest.ForestHarvest;
import violetarchive.world.forest.ForestListener;
import violetarchive.world.frost.FrostPopulator;
import violetarchive.world.frost.FrostTuning;
import violetarchive.world.sentry.SentryService;
import violetarchive.world.sentry.SentryTuning;
import violetarchive.world.shardling.ShardlingService;
import violetarchive.world.shardling.ShardlingTuning;

/**
 * The outer islands: the amethyst forest (generation, Resonant Shards from
 * crystals), the frozen underside of some island bellies (generation only),
 * Shardlings that wake in the forest, and the Archive Sentry on tower roofs.
 * Config lives under {@code world.forest}, {@code world.frost},
 * {@code world.shardling} and {@code world.sentry}.
 *
 * <p>Cross-module API: {@link #reflect} lets another module (for example a
 * parry) send a sentry's bullet back at it. Every live Shardling and Sentry is
 * registered in {@link violetarchive.combat.StaggerHub}.
 */
public final class WorldModule implements ArchiveModule {
    private static WorldModule instance;

    private VioletArchivePlugin plugin;
    private ShardlingService shardlings;
    private SentryService sentries;
    private ForestHarvest harvest;
    private FrostPopulator frost;

    @Override
    public String id() {
        return "world";
    }

    @Override
    public void enable(VioletArchivePlugin plugin) {
        instance = this;
        this.plugin = plugin;
        Settings settings = plugin.settings().section("world");
        var events = plugin.getServer().getPluginManager();

        AmethystForestPopulator forest = new AmethystForestPopulator(plugin,
                settings.section("forest").num("undergrowth", 1.0, 0.0, 2.0));
        frost = new FrostPopulator(plugin, FrostTuning.from(settings.section("frost")));
        List<BlockPopulator> populators = List.of(forest, frost);
        events.registerEvents(new ForestListener(populators), plugin);
        for (World world : Bukkit.getWorlds()) {
            ForestListener.attach(world, populators);
        }

        shardlings = new ShardlingService(plugin, ShardlingTuning.from(settings.section("shardling")));
        events.registerEvents(shardlings, plugin);
        shardlings.start();

        harvest = new ForestHarvest(ForestHarvest.rollFrom(settings.section("forest")), shardlings);
        events.registerEvents(harvest, plugin);

        sentries = new SentryService(plugin, SentryTuning.from(settings.section("sentry")));
        events.registerEvents(sentries, plugin);
        sentries.start();
    }

    @Override
    public void disable() {
        if (shardlings != null) {
            shardlings.shutdown();
        }
        if (sentries != null) {
            sentries.shutdown();
        }
        instance = null;
    }

    @Override
    public void debug(LiteralArgumentBuilder<CommandSourceStack> node) {
        WorldDebug.register(node, this);
    }

    VioletArchivePlugin plugin() {
        return plugin;
    }

    ShardlingService shardlings() {
        return shardlings;
    }

    SentryService sentries() {
        return sentries;
    }

    ForestHarvest harvest() {
        return harvest;
    }

    FrostPopulator frost() {
        return frost;
    }

    boolean enabled() {
        return plugin != null && shardlings != null;
    }

    /**
     * Sends a live Archive Sentry's bullet back at the sentry, credited to
     * {@code by}. The new bullet costs the sentry poise and opens its shell
     * when it lands. Returns the new bullet, or null if {@code bullet} is not a
     * sentry's bolt (or the module is disabled).
     */
    public static ShulkerBullet reflect(ShulkerBullet bullet, LivingEntity by) {
        WorldModule module = instance;
        return module == null || module.sentries == null ? null : module.sentries.reflect(bullet, by);
    }
}
