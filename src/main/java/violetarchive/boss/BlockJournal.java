package violetarchive.boss;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

/**
 * Crash insurance for lifted blocks. The moment a block leaves its hole, its
 * exact {@link BlockData} string is written into the chunk's persistent data
 * under a key made of the in-chunk position; it is removed when the block is
 * put back. If the server stops mid-throw, the next load of that chunk finds
 * the entry and restores the block (or drops it as an item when something
 * else now fills the hole).
 */
public final class BlockJournal {
    static final String PREFIX = "wlift_";
    private static final String NAMESPACE = "violetarchive";

    private BlockJournal() {
    }

    static NamespacedKey key(Block block) {
        return new NamespacedKey(NAMESPACE, PREFIX + (block.getX() & 15) + "_" + block.getY() + "_" + (block.getZ() & 15));
    }

    /** Remember that {@code block} (currently holding {@code data}) is about to be lifted. */
    public static void record(Block block, BlockData data) {
        block.getChunk().getPersistentDataContainer().set(key(block), PersistentDataType.STRING, data.getAsString());
    }

    public static void forget(Block block) {
        block.getChunk().getPersistentDataContainer().remove(key(block));
    }

    public static boolean has(Block block) {
        return block.getChunk().getPersistentDataContainer().has(key(block), PersistentDataType.STRING);
    }

    /** Number of journaled lifts in a chunk. */
    public static int size(Chunk chunk) {
        return entries(chunk.getPersistentDataContainer()).size();
    }

    /**
     * Puts {@code data} back into {@code hole} if the hole is still empty;
     * otherwise drops the block as an item so nothing is lost. Clears the
     * journal entry either way. Returns true if the block went back in place.
     */
    public static boolean restore(Block hole, BlockData data) {
        forget(hole);
        if (hole.getType().isAir()) {
            hole.setBlockData(data, false);
            return true;
        }
        Material item = data.getPlacementMaterial();
        if (item.isItem() && !item.isAir()) {
            Location at = hole.getLocation().add(0.5, 1.1, 0.5);
            hole.getWorld().dropItemNaturally(at, new ItemStack(item));
        }
        return false;
    }

    /**
     * Restores every journaled block of a freshly loaded chunk. Unknown or
     * broken entries are removed with a warning. Returns how many were handled.
     */
    public static int restoreChunk(Chunk chunk, Logger logger) {
        return restoreChunk(chunk, logger, block -> false);
    }

    /**
     * As {@link #restoreChunk(Chunk, Logger)}, skipping holes whose block is
     * still in the air right now ({@code held}): those come back through
     * their live lifted block.
     */
    public static int restoreChunk(Chunk chunk, Logger logger, Predicate<Block> held) {
        PersistentDataContainer pdc = chunk.getPersistentDataContainer();
        int handled = 0;
        for (NamespacedKey key : entries(pdc)) {
            Block hole = blockFor(chunk, key);
            if (hole != null && held.test(hole)) {
                continue;
            }
            String raw = pdc.get(key, PersistentDataType.STRING);
            pdc.remove(key);
            if (raw == null || hole == null) {
                logger.warning("Dropped a broken watcher journal entry " + key + " in chunk " + chunk.getX() + "," + chunk.getZ());
                continue;
            }
            BlockData data;
            try {
                data = Bukkit.createBlockData(raw);
            } catch (IllegalArgumentException exception) {
                logger.warning("Watcher journal entry " + key + " has unknown block data " + raw);
                continue;
            }
            restore(hole, data);
            handled++;
        }
        return handled;
    }

    private static List<NamespacedKey> entries(PersistentDataContainer pdc) {
        List<NamespacedKey> out = new ArrayList<>();
        for (NamespacedKey key : pdc.getKeys()) {
            if (NAMESPACE.equals(key.getNamespace()) && key.getKey().startsWith(PREFIX)) {
                out.add(key);
            }
        }
        return out;
    }

    private static Block blockFor(Chunk chunk, NamespacedKey key) {
        String[] parts = key.getKey().substring(PREFIX.length()).split("_");
        if (parts.length != 3) {
            return null;
        }
        try {
            int x = Integer.parseInt(parts[0]);
            int y = Integer.parseInt(parts[1]);
            int z = Integer.parseInt(parts[2]);
            if (x < 0 || x > 15 || z < 0 || z > 15
                    || y < chunk.getWorld().getMinHeight() || y >= chunk.getWorld().getMaxHeight()) {
                return null;
            }
            return chunk.getBlock(x, y, z);
        } catch (NumberFormatException exception) {
            return null;
        }
    }
}
