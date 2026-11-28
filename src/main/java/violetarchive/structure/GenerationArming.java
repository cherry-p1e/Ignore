package violetarchive.structure;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.TileState;
import org.bukkit.entity.Ageable;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Shulker;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.world.AsyncStructureGenerateEvent;

/**
 * Arms a library or tower while it is being generated, with no polling.
 *
 * <p>The game fires {@link AsyncStructureGenerateEvent} once for every chunk
 * the structure touches, usually on a world-generation thread. The chest and
 * its guard can land in different chunks (the library watcher is ~29 blocks
 * from the vault), so the lock id is derived from the structure instance
 * itself (world, structure key, placement cell, see {@link #instanceLock}):
 * every chunk of the same building computes the same UUID, and chest and
 * guard pair up without ever seeing each other.
 *
 * <p>The templates also carry the Bound as undressed template mobs
 * ({@link StructureKeys#ENEMY}). Generation may "finalize" them like natural
 * spawns (random gear, baby zombies); the entity transformer puts them back to
 * the template contract (adult, empty hands, persistent) and leaves the rest
 * to the enemy module.
 *
 * <p>The transformers only touch the block state / entity they are handed.
 * {@link ArchiveRepair} catches anything they miss when the chunk loads.
 */
public final class GenerationArming implements Listener {
    /** Structure-set spacing in chunks (archive.json). */
    public static final int SPACING = 32;
    /** Structure-set separation in chunks (archive.json). */
    public static final int SEPARATION = 16;
    /** How many chunks a building may reach from its start chunk. */
    public static final int REACH = 6;
    private static final NamespacedKey TRANSFORMER = new NamespacedKey("violetarchive", "arming");

    private final Supplier<StructureConfig> config;
    private final AtomicInteger chests = new AtomicInteger();
    private final AtomicInteger guards = new AtomicInteger();
    private final AtomicInteger bound = new AtomicInteger();

    public GenerationArming(Supplier<StructureConfig> config) {
        this.config = config;
    }

    @EventHandler
    public void onGenerate(AsyncStructureGenerateEvent event) {
        ArchiveKind kind = ArchiveKind.byStructure(event.getStructure().getKey().toString());
        if (kind == null) {
            return;
        }
        UUID lockId = instanceLock(event.getWorld().getUID(), kind, event.getChunkX(), event.getChunkZ());
        StructureConfig numbers = config.get();
        event.setBlockTransformer(TRANSFORMER, (region, x, y, z, current, state) -> {
            if (current.getType() != Material.CHEST || !(current instanceof TileState tile)) {
                return current;
            }
            if (Seals.lockId(tile) != null || Seals.kind(tile) != kind) {
                return current;
            }
            Seals.apply(tile, lockId);
            chests.incrementAndGet();
            return tile;
        });
        event.setEntityTransformer(TRANSFORMER, (region, x, y, z, entity, allowed) -> {
            if (entity instanceof Shulker shulker && GuardArming.armedKind(shulker) == null) {
                // Each archive template holds exactly one shulker: its guard.
                GuardArming.arm(shulker, kind, lockId, new int[] {x, y, z}, numbers);
                guards.incrementAndGet();
            } else if (entity instanceof Mob mob && keepTemplate(mob)) {
                bound.incrementAndGet();
            }
            return allowed;
        });
    }

    /** Chests sealed by the block transformer since enable (debug statistics). */
    public int chestsArmed() {
        return chests.get();
    }

    /** Guards armed by the entity transformer since enable (debug statistics). */
    public int guardsArmed() {
        return guards.get();
    }

    /** Bound template mobs placed by generation since enable (debug statistics). */
    public int boundPlaced() {
        return bound.get();
    }

    /**
     * Restores a Bound template mob to the template contract after the game's
     * spawn finalisation. Returns false when the mob is not a Bound template.
     */
    static boolean keepTemplate(Mob mob) {
        if (!mob.getPersistentDataContainer().has(StructureKeys.ENEMY, PersistentDataType.STRING)) {
            return false;
        }
        if (mob instanceof Ageable ageable) {
            ageable.setAdult();
        }
        mob.getEquipment().clear();
        mob.setCanPickupItems(false);
        mob.setPersistent(true);
        mob.setRemoveWhenFarAway(false);
        return true;
    }

    /**
     * The lock id every chunk of one structure instance agrees on.
     *
     * <p>The event only describes the chunk being placed (its bounding box is
     * clipped to that chunk), so the instance is identified by its placement
     * cell instead. {@code worldgen/structure_set/archive.json} uses
     * random_spread with spacing {@value #SPACING} and separation
     * {@value #SEPARATION}: each 32x32-chunk cell holds at most one library or
     * tower, whose start chunk sits at cell offset 0..15. A building reaches at
     * most {@value #REACH} chunks from its start (max_distance_from_center 80),
     * so shifting the cell grid by {@value #REACH} chunks puts every chunk of
     * one building into the same cell. Keep these numbers in step with
     * archive.json (DatapackTest checks them).
     */
    public static UUID instanceLock(UUID world, ArchiveKind kind, int chunkX, int chunkZ) {
        int cellX = Math.floorDiv(chunkX + REACH, SPACING);
        int cellZ = Math.floorDiv(chunkZ + REACH, SPACING);
        String seed = "violetarchive-seal:" + world + ":" + kind.structure() + ":" + cellX + ":" + cellZ;
        return UUID.nameUUIDFromBytes(seed.getBytes(StandardCharsets.UTF_8));
    }
}
