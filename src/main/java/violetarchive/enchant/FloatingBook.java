package violetarchive.enchant;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Item;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;
import violetarchive.item.ItemSettings;

/**
 * A dropped archive book (stored Vindicta, Ration or Anima) drifts upward
 * for a short time, as if the page still remembers the order's magic. One
 * shared ticker moves every floating book and stops when none is left.
 * A book dropped with no ground within 32 blocks below (over the void) does
 * not float, so it can still be caught.
 */
public final class FloatingBook implements Listener {
    private static final int GROUND_SEARCH = 32;

    private final JavaPlugin plugin;
    private final Map<Item, Integer> floating = new HashMap<>();
    private BukkitTask ticker;

    public FloatingBook(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSpawn(ItemSpawnEvent event) {
        Item item = event.getEntity();
        if (!ArchiveEnchants.isArchiveBook(item.getItemStack()) || !hasGround(item.getLocation())) {
            return;
        }
        int ticks = ItemSettings.current().floatTicks();
        if (ticks <= 0) {
            return;
        }
        floating.put(item, ticks);
        if (ticker == null) {
            ticker = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
        }
    }

    /** One step for every floating book; stops the ticker when none is left. */
    public void tick() {
        for (Iterator<Map.Entry<Item, Integer>> it = floating.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<Item, Integer> entry = it.next();
            Item item = entry.getKey();
            int left = entry.getValue();
            if (left <= 0 || !item.isValid() || item.isDead()) {
                it.remove();
                continue;
            }
            entry.setValue(left - 1);
            Vector velocity = item.getVelocity();
            velocity.setY(0.05);
            item.setVelocity(velocity);
        }
        if (floating.isEmpty()) {
            stop();
        }
    }

    public int count() {
        return floating.size();
    }

    public boolean running() {
        return ticker != null;
    }

    public void stop() {
        if (ticker != null) {
            ticker.cancel();
            ticker = null;
        }
    }

    /** True if some non-passable block lies within 32 blocks below. */
    static boolean hasGround(Location at) {
        World world = at.getWorld();
        int x = at.getBlockX();
        int z = at.getBlockZ();
        int bottom = Math.max(world.getMinHeight(), at.getBlockY() - GROUND_SEARCH);
        for (int y = Math.min(at.getBlockY(), world.getMaxHeight() - 1); y >= bottom; y--) {
            if (!world.getBlockAt(x, y, z).isPassable()) {
                return true;
            }
        }
        return false;
    }
}
