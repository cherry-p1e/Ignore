package violetarchive.world.forest;

import java.util.List;
import org.bukkit.World;
import org.bukkit.event.EventHandler;
import org.bukkit.generator.BlockPopulator;
import org.bukkit.event.Listener;
import org.bukkit.event.world.WorldInitEvent;

/**
 * Adds the outer-island populators to End worlds, in order: the forest
 * first (it paints whole columns), then the frozen underside (it repaints
 * the cells under island bellies). One shared instance of each is used.
 */
public final class ForestListener implements Listener {
    private final List<BlockPopulator> populators;

    public ForestListener(List<BlockPopulator> populators) {
        this.populators = List.copyOf(populators);
    }

    @EventHandler
    public void onInit(WorldInitEvent event) {
        attach(event.getWorld(), populators);
    }

    public static void attach(World world, List<BlockPopulator> populators) {
        if (world.getEnvironment() != World.Environment.THE_END) {
            return;
        }
        for (BlockPopulator populator : populators) {
            if (!world.getPopulators().contains(populator)) {
                world.getPopulators().add(populator);
            }
        }
    }
}
