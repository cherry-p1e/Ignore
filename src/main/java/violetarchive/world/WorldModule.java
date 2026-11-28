package violetarchive.world;

import org.bukkit.Bukkit;
import org.bukkit.World;
import violetarchive.VioletArchivePlugin;
import violetarchive.core.ArchiveModule;

/** The amethyst forest and the creatures of the outer islands. */
public final class WorldModule implements ArchiveModule {
    @Override
    public String id() {
        return "world";
    }

    @Override
    public void enable(VioletArchivePlugin plugin) {
        AmethystForestPopulator populator = new AmethystForestPopulator(plugin);
        plugin.getServer().getPluginManager().registerEvents(new ForestListener(populator), plugin);
        for (World world : Bukkit.getWorlds()) {
            ForestListener.attach(world, populator);
        }
    }
}
