package violetarchive.item;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import org.bukkit.Bukkit;
import org.bukkit.plugin.PluginManager;
import violetarchive.VioletArchivePlugin;
import violetarchive.core.ArchiveModule;
import violetarchive.enchant.AnimaGuard;
import violetarchive.enchant.AnimaService;
import violetarchive.enchant.FloatingBook;
import violetarchive.enchant.RationService;
import violetarchive.enchant.VindictaListener;

/**
 * Archive items and the three enchantments: Watcher's Blade (blocking and
 * perfect parry), Resonant Shard (rendered names, guarded against vanilla
 * recipes), the Ration and Anima book recipes, and the Ration, Anima and
 * Vindicta behaviour plus floating archive books.
 */
public final class ItemModule implements ArchiveModule {
    private VioletArchivePlugin plugin;
    private MarkedItems marked;
    private ArchiveRecipes recipes;
    private RationService ration;
    private AnimaService anima;
    private AnimaGuard animaGuard;
    private VindictaListener vindicta;
    private FloatingBook floating;

    @Override
    public String id() {
        return "items";
    }

    @Override
    public void enable(VioletArchivePlugin plugin) {
        this.plugin = plugin;
        ItemSettings settings = ItemSettings.read(plugin.settings(), plugin.getConfig());
        ItemSettings.use(settings);
        marked = new MarkedItems(plugin, plugin.translations());
        recipes = new ArchiveRecipes();
        ration = new RationService(plugin);
        anima = new AnimaService();
        animaGuard = new AnimaGuard(anima);
        vindicta = new VindictaListener(plugin);
        floating = new FloatingBook(plugin);
        PluginManager events = plugin.getServer().getPluginManager();
        events.registerEvents(marked, plugin);
        events.registerEvents(recipes, plugin);
        events.registerEvents(new ShardGuard(), plugin);
        events.registerEvents(new BladeParry(), plugin);
        events.registerEvents(vindicta, plugin);
        events.registerEvents(floating, plugin);
        events.registerEvents(ration, plugin);
        events.registerEvents(anima, plugin);
        events.registerEvents(animaGuard, plugin);
        int added = recipes.register();
        if (added != ArchiveRecipes.KEYS.size()) {
            plugin.getLogger().warning("Only " + added + " of " + ArchiveRecipes.KEYS.size()
                    + " archive book recipes were registered (enchantment missing?)");
        }
        anima.catchUp();
        Bukkit.getScheduler().runTaskTimer(plugin, ration::tick, settings.rationIntervalTicks(), settings.rationIntervalTicks());
        Bukkit.getScheduler().runTaskTimer(plugin, anima::tick, settings.stepIntervalTicks(), settings.stepIntervalTicks());
    }

    @Override
    public void disable() {
        if (floating != null) {
            floating.stop();
        }
        if (recipes != null) {
            recipes.unregister();
        }
    }

    @Override
    public void debug(LiteralArgumentBuilder<CommandSourceStack> node) {
        ItemDebug.build(node, this);
    }

    VioletArchivePlugin plugin() {
        return plugin;
    }

    MarkedItems marked() {
        return marked;
    }

    ArchiveRecipes recipes() {
        return recipes;
    }

    RationService ration() {
        return ration;
    }

    AnimaService anima() {
        return anima;
    }

    AnimaGuard animaGuard() {
        return animaGuard;
    }

    VindictaListener vindicta() {
        return vindicta;
    }

    FloatingBook floating() {
        return floating;
    }
}
