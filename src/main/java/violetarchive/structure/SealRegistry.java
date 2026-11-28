package violetarchive.structure;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.TileState;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

/**
 * Where the seals are. Two layers:
 *
 * <ul>
 *   <li>a persistent record in each world's data: lock id -> chest position
 *       (and, once the guard dies, lock id -> death position), so a lost key
 *       always knows where to return and the key song knows where to point;</li>
 *   <li>an in-memory index of archive chests in loaded chunks (sealed or still
 *       waiting to be paired with their guard), filled on chunk load and
 *       cleared on unload, used by the seal glow and the repair pass.</li>
 * </ul>
 *
 * Main thread only.
 */
public final class SealRegistry {
    /** One archive chest in a loaded chunk. {@code lockId} is null while pending. */
    public record Spot(World world, int x, int y, int z, UUID lockId, ArchiveKind kind) {
        public Location center() {
            return new Location(world, x + 0.5, y + 0.5, z + 0.5);
        }

        public Block block() {
            return world.getBlockAt(x, y, z);
        }
    }

    private final Map<UUID, Map<Long, Map<Long, Spot>>> loaded = new HashMap<>();

    // --- in-memory index of loaded chunks ---------------------------------

    /** Re-reads every chest in the chunk. Returns the archive chests found. */
    public List<Spot> scan(Chunk chunk) {
        Map<Long, Spot> spots = new HashMap<>();
        Collection<BlockState> chests = chunk.getTileEntities(block -> block.getType() == Material.CHEST, false);
        for (BlockState state : chests) {
            if (!(state instanceof TileState tile)) {
                continue;
            }
            UUID lockId = Seals.lockId(tile);
            ArchiveKind kind = Seals.kind(tile);
            if (lockId == null && kind == null) {
                continue;
            }
            Spot spot = new Spot(chunk.getWorld(), state.getX(), state.getY(), state.getZ(), lockId, kind);
            spots.put(blockKey(spot.x, spot.y, spot.z), spot);
            if (lockId != null) {
                remember(chunk.getWorld(), lockId, spot.x, spot.y, spot.z);
            }
        }
        Map<Long, Map<Long, Spot>> world = loaded.computeIfAbsent(chunk.getWorld().getUID(), id -> new HashMap<>());
        if (spots.isEmpty()) {
            world.remove(chunk.getChunkKey());
        } else {
            world.put(chunk.getChunkKey(), spots);
        }
        return new ArrayList<>(spots.values());
    }

    /** Re-reads one block (after sealing, unsealing or breaking it). */
    public void refresh(Block block) {
        if (block.getWorld().isChunkLoaded(block.getX() >> 4, block.getZ() >> 4)) {
            scan(block.getChunk());
        }
    }

    public void forget(Chunk chunk) {
        Map<Long, Map<Long, Spot>> world = loaded.get(chunk.getWorld().getUID());
        if (world != null) {
            world.remove(chunk.getChunkKey());
        }
    }

    public void forget(World world) {
        loaded.remove(world.getUID());
    }

    /** Every archive chest in loaded chunks. */
    public List<Spot> loadedSpots() {
        List<Spot> all = new ArrayList<>();
        for (Map<Long, Map<Long, Spot>> world : loaded.values()) {
            for (Map<Long, Spot> chunk : world.values()) {
                all.addAll(chunk.values());
            }
        }
        return all;
    }

    /** Archive chests in loaded chunks of one world. */
    public List<Spot> loadedSpots(World world) {
        List<Spot> all = new ArrayList<>();
        Map<Long, Map<Long, Spot>> chunks = loaded.get(world.getUID());
        if (chunks != null) {
            for (Map<Long, Spot> chunk : chunks.values()) {
                all.addAll(chunk.values());
            }
        }
        return all;
    }

    /** The indexed spot at this block, or null. */
    public Spot at(Block block) {
        Map<Long, Map<Long, Spot>> chunks = loaded.get(block.getWorld().getUID());
        if (chunks == null) {
            return null;
        }
        Map<Long, Spot> chunk = chunks.get(Chunk.getChunkKey(block.getX() >> 4, block.getZ() >> 4));
        return chunk == null ? null : chunk.get(blockKey(block.getX(), block.getY(), block.getZ()));
    }

    // --- persistent records -------------------------------------------------

    /** Stores lock id -> chest position in the world's data. */
    public void remember(World world, UUID lockId, int x, int y, int z) {
        int[] current = read(world, StructureKeys.SEALS, lockId);
        if (current != null && current[0] == x && current[1] == y && current[2] == z) {
            return;
        }
        write(world, StructureKeys.SEALS, lockId, new int[] {x, y, z});
    }

    /** The chest position of a seal anywhere in this world, or null. */
    public int[] chest(World world, UUID lockId) {
        return read(world, StructureKeys.SEALS, lockId);
    }

    /** Finds the world that holds this seal. Returns null when no world knows it. */
    public Location chestAnywhere(UUID lockId, World preferred) {
        if (preferred != null) {
            int[] pos = chest(preferred, lockId);
            if (pos != null) {
                return new Location(preferred, pos[0], pos[1], pos[2]);
            }
        }
        for (World world : org.bukkit.Bukkit.getWorlds()) {
            int[] pos = chest(world, lockId);
            if (pos != null) {
                return new Location(world, pos[0], pos[1], pos[2]);
            }
        }
        return null;
    }

    public void rememberDeath(World world, UUID lockId, int x, int y, int z) {
        write(world, StructureKeys.KEY_HOMES, lockId, new int[] {x, y, z});
    }

    /** Where the guard of this seal died, or null. */
    public Location death(UUID lockId, World preferred) {
        if (preferred != null) {
            int[] pos = read(preferred, StructureKeys.KEY_HOMES, lockId);
            if (pos != null) {
                return new Location(preferred, pos[0], pos[1], pos[2]);
            }
        }
        for (World world : org.bukkit.Bukkit.getWorlds()) {
            int[] pos = read(world, StructureKeys.KEY_HOMES, lockId);
            if (pos != null) {
                return new Location(world, pos[0], pos[1], pos[2]);
            }
        }
        return null;
    }

    /** True when this seal's guard has already died (its key exists somewhere). */
    public boolean guardDied(World world, UUID lockId) {
        return read(world, StructureKeys.KEY_HOMES, lockId) != null;
    }

    /** Drops both records of a broken seal. */
    public void erase(World world, UUID lockId) {
        delete(world, StructureKeys.SEALS, lockId);
        delete(world, StructureKeys.KEY_HOMES, lockId);
    }

    /** Drops every seal record whose chest lies inside the box (test-site cleanup). */
    public void eraseWithin(World world, int x0, int y0, int z0, int x1, int y1, int z1) {
        PersistentDataContainer box = world.getPersistentDataContainer()
                .get(StructureKeys.SEALS, PersistentDataType.TAG_CONTAINER);
        if (box == null) {
            return;
        }
        for (NamespacedKey key : box.getKeys()) {
            int[] pos = box.get(key, PersistentDataType.INTEGER_ARRAY);
            UUID lockId = Seals.parse(key.getKey());
            if (pos != null && pos.length == 3 && lockId != null
                    && pos[0] >= x0 && pos[0] <= x1 && pos[1] >= y0 && pos[1] <= y1 && pos[2] >= z0 && pos[2] <= z1) {
                erase(world, lockId);
            }
        }
    }

    /** Number of seals recorded in this world's data. */
    public int recorded(World world) {
        PersistentDataContainer box = world.getPersistentDataContainer()
                .get(StructureKeys.SEALS, PersistentDataType.TAG_CONTAINER);
        return box == null ? 0 : box.getKeys().size();
    }

    private static int[] read(World world, NamespacedKey table, UUID lockId) {
        PersistentDataContainer box = world.getPersistentDataContainer().get(table, PersistentDataType.TAG_CONTAINER);
        if (box == null) {
            return null;
        }
        int[] pos = box.get(entry(lockId), PersistentDataType.INTEGER_ARRAY);
        return pos != null && pos.length == 3 ? pos : null;
    }

    private static void write(World world, NamespacedKey table, UUID lockId, int[] pos) {
        PersistentDataContainer root = world.getPersistentDataContainer();
        PersistentDataContainer box = root.get(table, PersistentDataType.TAG_CONTAINER);
        if (box == null) {
            box = root.getAdapterContext().newPersistentDataContainer();
        }
        box.set(entry(lockId), PersistentDataType.INTEGER_ARRAY, pos);
        root.set(table, PersistentDataType.TAG_CONTAINER, box);
    }

    private static void delete(World world, NamespacedKey table, UUID lockId) {
        PersistentDataContainer root = world.getPersistentDataContainer();
        PersistentDataContainer box = root.get(table, PersistentDataType.TAG_CONTAINER);
        if (box == null || !box.has(entry(lockId))) {
            return;
        }
        box.remove(entry(lockId));
        root.set(table, PersistentDataType.TAG_CONTAINER, box);
    }

    private static NamespacedKey entry(UUID lockId) {
        return new NamespacedKey("violetarchive", lockId.toString());
    }

    private static long blockKey(int x, int y, int z) {
        return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | (y & 0xFFF);
    }
}
