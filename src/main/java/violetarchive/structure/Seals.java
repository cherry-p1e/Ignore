package violetarchive.structure;

import java.util.UUID;
import org.bukkit.block.Block;
import org.bukkit.block.Lockable;
import org.bukkit.block.TileState;
import org.bukkit.loot.LootTable;
import org.bukkit.loot.Lootable;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import violetarchive.Keys;
import violetarchive.item.ArchiveItems;

/**
 * Reads and writes the seal on a chest. A seal is two things that always go
 * together: the {@code lock_id} UUID in the chest's persistent data and the
 * vanilla lock component built from {@link ArchiveItems#lockTemplate}. The
 * vanilla lock alone already refuses every player; the plugin lets the
 * matching key through (see {@link SealListener}).
 *
 * <p>Methods that take a {@link TileState} only touch that state object, so
 * they are safe inside world-generation transformers. Methods that take a
 * {@link Block} touch the world and must run on the main thread.
 */
public final class Seals {
    private Seals() {
    }

    /** The seal's lock id, or null when the block is not a sealed container. */
    public static UUID lockId(Block block) {
        if (block == null || !(block.getState(false) instanceof TileState tile)) {
            return null;
        }
        return lockId(tile);
    }

    public static UUID lockId(TileState tile) {
        return parse(tile.getPersistentDataContainer().get(Keys.LOCK_ID, PersistentDataType.STRING));
    }

    /**
     * Which archive this chest belongs to: the template marker first, then
     * the loot table while it is still unopened. Null for other chests.
     */
    public static ArchiveKind kind(TileState tile) {
        Byte slot = tile.getPersistentDataContainer().get(StructureKeys.SEAL_SLOT, PersistentDataType.BYTE);
        if (slot != null) {
            ArchiveKind kind = ArchiveKind.bySlot(slot);
            if (kind != null) {
                return kind;
            }
        }
        if (tile instanceof Lootable lootable) {
            LootTable table = lootable.getLootTable();
            if (table != null) {
                return ArchiveKind.byLootTable(table.getKey().toString());
            }
        }
        return null;
    }

    /** An archive chest that should be sealed but is not (yet). */
    public static boolean pending(TileState tile) {
        return lockId(tile) == null && kind(tile) != null;
    }

    /** Writes the seal onto a state object without touching the world. */
    public static void apply(TileState tile, UUID lockId) {
        tile.getPersistentDataContainer().set(Keys.LOCK_ID, PersistentDataType.STRING, lockId.toString());
        if (tile instanceof Lockable lockable) {
            lockable.setLockItem(ArchiveItems.lockTemplate(lockId));
        }
    }

    /** Seals a placed container. Returns false when the block cannot carry a lock. */
    public static boolean seal(Block block, UUID lockId) {
        if (!(block.getState() instanceof TileState tile) || !(tile instanceof Lockable)) {
            return false;
        }
        apply(tile, lockId);
        return tile.update(true, false);
    }

    /** Removes the seal for good: lock component, lock id and template marker. */
    public static boolean unseal(Block block) {
        if (!(block.getState() instanceof TileState tile)) {
            return false;
        }
        PersistentDataContainer data = tile.getPersistentDataContainer();
        data.remove(Keys.LOCK_ID);
        data.remove(StructureKeys.SEAL_SLOT);
        if (tile instanceof Lockable lockable) {
            lockable.setLockItem(null);
        }
        return tile.update(true, false);
    }

    /** True when the vanilla lock component is present. */
    public static boolean vanillaLocked(Block block) {
        return block.getState(false) instanceof Lockable lockable && lockable.isLocked();
    }

    static UUID parse(String raw) {
        if (raw == null) {
            return null;
        }
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }
}
