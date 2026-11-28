package violetarchive.boss;

import violetarchive.VioletArchivePlugin;
import violetarchive.core.ArchiveModule;
import violetarchive.structure.WatcherMind;

/** The Purpur Watcher boss in the library yard. */
public final class WatcherModule implements ArchiveModule {
    private WatcherMind mind;

    @Override
    public String id() {
        return "watcher";
    }

    @Override
    public void enable(VioletArchivePlugin plugin) {
        mind = new WatcherMind(plugin);
        plugin.getServer().getPluginManager().registerEvents(mind, plugin);
        mind.start();
    }

    @Override
    public void disable() {
        if (mind != null) {
            mind.shutdown();
        }
    }
}
