package violetarchive.structure;

import violetarchive.VioletArchivePlugin;
import violetarchive.core.ArchiveModule;

/** Generated archives: arming, seals (locks), keys and extra loot. */
public final class StructureModule implements ArchiveModule {
    @Override
    public String id() {
        return "structure";
    }

    @Override
    public void enable(VioletArchivePlugin plugin) {
        var events = plugin.getServer().getPluginManager();
        events.registerEvents(new StructureListener(plugin), plugin);
        events.registerEvents(new ArchiveLock(), plugin);
        events.registerEvents(new ArchiveLoot(plugin), plugin);
    }
}
