package violetarchive;

import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;
import violetarchive.boss.WatcherModule;
import violetarchive.bound.BoundModule;
import violetarchive.combat.AttackStrength;
import violetarchive.combat.BlockableHits;
import violetarchive.core.ArchiveModule;
import violetarchive.core.Settings;
import violetarchive.core.Transients;
import violetarchive.debug.DebugRoot;
import violetarchive.item.ItemModule;
import violetarchive.item.Translations;
import violetarchive.structure.StructureModule;
import violetarchive.world.WorldModule;

/**
 * Runtime entry. The datapack and enchantments are registered earlier by
 * {@link violetarchive.bootstrap.VioletArchiveBootstrap}. Every feature lives
 * in an {@link ArchiveModule}; this class only wires them.
 */
public final class VioletArchivePlugin extends JavaPlugin {
    private static VioletArchivePlugin instance;
    private final List<ArchiveModule> modules = List.of(
            new ItemModule(),
            new StructureModule(),
            new WatcherModule(),
            new BoundModule(),
            new WorldModule());
    private Translations translations;
    private Settings settings;

    public VioletArchivePlugin() {
        instance = this;
        getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event ->
                DebugRoot.register(event.registrar(), modules));
    }

    public static VioletArchivePlugin get() {
        return instance;
    }

    public Translations translations() {
        return translations;
    }

    public Settings settings() {
        return settings;
    }

    @SuppressWarnings("unchecked")
    public <T extends ArchiveModule> T module(Class<T> type) {
        for (ArchiveModule module : modules) {
            if (type.isInstance(module)) {
                return (T) module;
            }
        }
        throw new IllegalArgumentException("No module " + type.getSimpleName());
    }

    @Override
    public void onEnable() {
        saveDefaultConfig();
        settings = new Settings(getConfig(), getLogger());
        translations = new Translations();
        translations.register();
        getServer().getPluginManager().registerEvents(new Transients(), this);
        getServer().getPluginManager().registerEvents(new AttackStrength(), this);
        getServer().getPluginManager().registerEvents(new BlockableHits(), this);
        Bukkit.getScheduler().runTaskTimer(this, Transients::prune, 100L, 100L);
        for (ArchiveModule module : modules) {
            module.enable(this);
        }
    }

    @Override
    public void onDisable() {
        for (int i = modules.size() - 1; i >= 0; i--) {
            try {
                modules.get(i).disable();
            } catch (RuntimeException exception) {
                getLogger().warning("Module " + modules.get(i).id() + " failed to disable: " + exception);
            }
        }
        Transients.removeAll();
        AttackStrength.clear();
        getServer().getScheduler().cancelTasks(this);
        if (translations != null) {
            translations.unregister();
        }
    }
}
