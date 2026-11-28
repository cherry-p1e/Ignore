package violetarchive.enchant;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.Container;
import org.bukkit.block.TileState;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Directional;
import org.bukkit.block.data.MultipleFacing;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.persistence.PersistentDataType;
import violetarchive.Keys;
import violetarchive.fx.Signals;
import violetarchive.item.ItemSettings;

/**
 * A placed Anima box walks after the player who placed it, one block per
 * step, rolling its lid a quarter turn each time. The tile remembers the
 * owner ({@code anima_owner}); the enchantment itself lives on the item and
 * is put back by {@link AnimaGuard} whenever the block turns into an item.
 *
 * <p>A step never happens while anyone has the box open, only enters air,
 * needs solid ground below, and is refused when leaving would strand a block
 * that rests on or hangs from the box. Everything the box holds (contents,
 * custom name, lock, loot table, data) moves with it.
 */
public final class AnimaService implements Listener {
    private static final BlockFace[] SIDES = {BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST};

    private final Set<Pos> boxes = new HashSet<>();
    private final Map<Pos, Integer> lastRefuse = new HashMap<>();

    public void catchUp() {
        for (World world : Bukkit.getWorlds()) {
            for (Chunk chunk : world.getLoadedChunks()) {
                inspect(chunk);
            }
        }
    }

    public int size() {
        return boxes.size();
    }

    public void tick() {
        ItemSettings settings = ItemSettings.current();
        for (Pos pos : new ArrayList<>(boxes)) {
            World world = Bukkit.getWorld(pos.world);
            if (world == null) {
                boxes.remove(pos);
                continue;
            }
            if (!world.isChunkLoaded(pos.x >> 4, pos.z >> 4)) {
                continue;
            }
            Block block = world.getBlockAt(pos.x, pos.y, pos.z);
            UUID ownerId = owner(block);
            if (ownerId == null) {
                boxes.remove(pos);
                continue;
            }
            Player owner = Bukkit.getPlayer(ownerId);
            if (owner == null || owner.getWorld() != world || owner.isDead()) {
                continue;
            }
            Location center = block.getLocation().add(0.5, 0.5, 0.5);
            double eyeDistance = owner.getEyeLocation().distance(center);
            if (!AnimaStep.shouldFollow(eyeDistance, settings.followDistance(), settings.minDistance())) {
                continue;
            }
            follow(block, owner.getLocation().getX() - center.getX(), owner.getLocation().getZ() - center.getZ());
        }
    }

    /**
     * Tries one step toward the offset (dx, dz). Returns the new block, or null
     * if the box stayed (open, blocked, or it would strand a neighbour); a
     * blocked box shows a small refusal now and then.
     */
    public Block follow(Block block, double dx, double dz) {
        if (!(block.getState(false) instanceof Container live) || !live.getInventory().getViewers().isEmpty()) {
            return null;
        }
        int[] step = wouldStrand(block) ? null : AnimaStep.choose(dx, dz, (sx, sy, sz) -> canEnter(block, sx, sy, sz));
        if (step == null) {
            refuse(block);
            return null;
        }
        return move(block, step[0], step[1], step[2]);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        Block block = event.getBlockPlaced();
        if (!Tag.SHULKER_BOXES.isTagged(block.getType())
                || !ArchiveEnchants.has(event.getItemInHand(), ArchiveEnchants.ANIMA)) {
            return;
        }
        if (!(block.getState() instanceof TileState tile)) {
            return;
        }
        tile.getPersistentDataContainer().set(
                Keys.ANIMA_OWNER, PersistentDataType.STRING, event.getPlayer().getUniqueId().toString());
        tile.update(true, false);
        track(block);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        forget(event.getBlock());
    }

    @EventHandler
    public void onUnload(ChunkUnloadEvent event) {
        int chunkX = event.getChunk().getX();
        int chunkZ = event.getChunk().getZ();
        UUID worldId = event.getWorld().getUID();
        boxes.removeIf(pos -> pos.world.equals(worldId) && (pos.x >> 4) == chunkX && (pos.z >> 4) == chunkZ);
        lastRefuse.keySet().removeIf(pos -> pos.world.equals(worldId) && (pos.x >> 4) == chunkX && (pos.z >> 4) == chunkZ);
    }

    @EventHandler
    public void onLoad(ChunkLoadEvent event) {
        inspect(event.getChunk());
    }

    /** Starts tracking a placed box (it must already carry an owner). */
    public void track(Block block) {
        boxes.add(Pos.of(block));
    }

    public void forget(Block block) {
        Pos pos = Pos.of(block);
        boxes.remove(pos);
        lastRefuse.remove(pos);
    }

    /** The owner stored in a placed box, or null if the block is no Anima box. */
    public static UUID owner(Block block) {
        if (!Tag.SHULKER_BOXES.isTagged(block.getType()) || !(block.getState(false) instanceof TileState tile)) {
            return null;
        }
        String raw = tile.getPersistentDataContainer().get(Keys.ANIMA_OWNER, PersistentDataType.STRING);
        if (raw == null) {
            return null;
        }
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    public static boolean isAnima(Block block) {
        return owner(block) != null;
    }

    private void inspect(Chunk chunk) {
        for (BlockState state : chunk.getTileEntities(block -> Tag.SHULKER_BOXES.isTagged(block.getType()), false)) {
            if (state instanceof TileState tile
                    && tile.getPersistentDataContainer().has(Keys.ANIMA_OWNER, PersistentDataType.STRING)) {
                boxes.add(new Pos(chunk.getWorld().getUID(), state.getX(), state.getY(), state.getZ()));
            }
        }
    }

    /** Only air (or cave air) with something solid below, inside loaded chunks and the world's height. */
    static boolean canEnter(Block from, int sx, int sy, int sz) {
        World world = from.getWorld();
        int x = from.getX() + sx;
        int y = from.getY() + sy;
        int z = from.getZ() + sz;
        if (y - 1 < world.getMinHeight() || y >= world.getMaxHeight() || !world.isChunkLoaded(x >> 4, z >> 4)) {
            return false;
        }
        Material dest = world.getBlockAt(x, y, z).getType();
        if (dest != Material.AIR && dest != Material.CAVE_AIR) {
            return false;
        }
        if (sy > 0 && !from.getRelative(BlockFace.UP).isEmpty()) {
            // Climbing needs headroom above the box itself, or it would pass through a ceiling.
            return false;
        }
        return world.getBlockAt(x, y - 1, z).getType().isSolid();
    }

    /**
     * True if leaving would leave something floating: a non-full or falling
     * block on top (torch, carpet, sand...), or a block hanging on a side
     * face (wall torch, sign, ladder, button, vines).
     */
    public static boolean wouldStrand(Block box) {
        Block up = box.getRelative(BlockFace.UP);
        Material top = up.getType();
        if (!top.isAir() && (!top.isOccluding() || top.hasGravity())) {
            return true;
        }
        for (BlockFace face : SIDES) {
            Block side = box.getRelative(face);
            if (side.getType().isAir() || side.getType().isOccluding()) {
                continue;
            }
            BlockData data = side.getBlockData();
            if (data instanceof Directional directional && directional.getFacing() == face) {
                return true;
            }
            if (data instanceof MultipleFacing facing && facing.hasFace(face.getOppositeFace())) {
                return true;
            }
        }
        return false;
    }

    private Block move(Block block, int sx, int sy, int sz) {
        World world = block.getWorld();
        Block dest = world.getBlockAt(block.getX() + sx, block.getY() + sy, block.getZ() + sz);
        BlockState snapshot = block.getState();
        BlockData data = block.getBlockData().clone();
        AnimaRoll travel = sx > 0 ? AnimaRoll.EAST : sx < 0 ? AnimaRoll.WEST : sz > 0 ? AnimaRoll.SOUTH : AnimaRoll.NORTH;
        if (data instanceof Directional directional) {
            AnimaRoll current = roll(directional.getFacing());
            BlockFace face = face(current == null ? AnimaRoll.UP
                    : AnimaRoll.nextOpen(travel, current, roll -> lidFree(dest, face(roll), block)));
            if (directional.getFaces().contains(face)) {
                directional.setFacing(face);
            }
        }
        BlockState moved = snapshot.copy(dest.getLocation());
        moved.setBlockData(data);
        if (block.getState(false) instanceof Container live) {
            live.getInventory().clear();
        }
        Location from = block.getLocation().add(0.5, 0.5, 0.5);
        block.setType(Material.AIR, false);
        moved.update(true, false);
        forget(block);
        track(dest);
        Location to = dest.getLocation().add(0.5, 0.5, 0.5);
        world.playSound(from, Sound.BLOCK_SHULKER_BOX_OPEN, SoundCategory.BLOCKS, 0.35f, 1.3f);
        world.playSound(to, Sound.BLOCK_SHULKER_BOX_CLOSE, SoundCategory.BLOCKS, 0.35f, 1.3f);
        world.spawnParticle(Particle.END_ROD, to, 4, 0.3, 0.3, 0.3, 0.01);
        return dest;
    }

    /** True when the lid of a box at {@code at} facing {@code face} has room to open ({@code leaving} becomes air). */
    private static boolean lidFree(Block at, BlockFace face, Block leaving) {
        Block next = at.getRelative(face);
        return next.equals(leaving) || next.isPassable();
    }

    private void refuse(Block block) {
        Pos pos = Pos.of(block);
        int now = Bukkit.getCurrentTick();
        Integer last = lastRefuse.get(pos);
        if (last != null && now - last < ItemSettings.current().refuseIntervalTicks()) {
            return;
        }
        lastRefuse.put(pos, now);
        Signals.refuse(block.getLocation().add(0.5, 1.05, 0.5));
    }

    private static AnimaRoll roll(BlockFace face) {
        return switch (face) {
            case UP -> AnimaRoll.UP;
            case DOWN -> AnimaRoll.DOWN;
            case NORTH -> AnimaRoll.NORTH;
            case SOUTH -> AnimaRoll.SOUTH;
            case EAST -> AnimaRoll.EAST;
            case WEST -> AnimaRoll.WEST;
            default -> null;
        };
    }

    private static BlockFace face(AnimaRoll roll) {
        return switch (roll) {
            case UP -> BlockFace.UP;
            case DOWN -> BlockFace.DOWN;
            case NORTH -> BlockFace.NORTH;
            case SOUTH -> BlockFace.SOUTH;
            case EAST -> BlockFace.EAST;
            case WEST -> BlockFace.WEST;
        };
    }

    private record Pos(UUID world, int x, int y, int z) {
        private static Pos of(Block block) {
            return new Pos(block.getWorld().getUID(), block.getX(), block.getY(), block.getZ());
        }
    }
}
