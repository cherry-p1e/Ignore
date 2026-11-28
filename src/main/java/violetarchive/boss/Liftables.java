package violetarchive.boss;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.TileState;
import org.bukkit.entity.Hanging;
import org.bukkit.entity.Shulker;

/**
 * Which blocks the Watcher may lift. Only whitelisted plain full blocks, never
 * a block entity, never the shulker's own block or the block it is attached
 * to, never a block already lifted. Every neighbour must be air or a full
 * solid block, and the block above must be air (so it has room to rise and
 * nothing resting on it pops off). Hanging entities on it rule it out too.
 */
public final class Liftables {
    private static final BlockFace[] FACES = {
            BlockFace.UP, BlockFace.DOWN, BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST};
    private final Set<Material> whitelist;

    public Liftables(Set<Material> whitelist) {
        this.whitelist = whitelist;
    }

    /** Full check for one block relative to a watcher. */
    public boolean canLift(Block block, Shulker watcher) {
        Block self = watcher.getLocation().getBlock();
        Block seat = self.getRelative(watcher.getAttachedFace());
        if (block.equals(self) || block.equals(seat)) {
            return false;
        }
        return plain(block) && !BlockJournal.has(block) && noHanging(block);
    }

    /** Material, block-entity and neighbour rules (no entity lookups). */
    boolean plain(Block block) {
        if (!whitelist.contains(block.getType())) {
            return false;
        }
        if (block.getState(false) instanceof TileState) {
            return false;
        }
        for (BlockFace face : FACES) {
            Material n = block.getRelative(face).getType();
            if (face == BlockFace.UP ? !n.isAir() : !(n.isAir() || n.isOccluding())) {
                return false;
            }
        }
        return true;
    }

    private static boolean noHanging(Block block) {
        return block.getWorld().getNearbyEntitiesByType(Hanging.class,
                block.getLocation().add(0.5, 0.5, 0.5), 1.1).isEmpty();
    }

    /**
     * Up to {@code count} random liftable blocks within {@code radius} of the
     * watcher and at least {@code minDistance} from it, skipping {@code taken}.
     */
    public List<Block> pick(Shulker watcher, double radius, double minDistance, int count, Collection<Block> taken) {
        Block center = watcher.getLocation().getBlock();
        int r = (int) Math.ceil(radius);
        double r2 = radius * radius;
        double min2 = minDistance * minDistance;
        List<Block> plain = new ArrayList<>();
        for (int dx = -r; dx <= r; dx++) {
            for (int dy = -r; dy <= r; dy++) {
                for (int dz = -r; dz <= r; dz++) {
                    double d2 = dx * dx + dy * dy + dz * dz;
                    if (d2 > r2 || d2 < min2) {
                        continue;
                    }
                    int y = center.getY() + dy;
                    if (y <= center.getWorld().getMinHeight() || y >= center.getWorld().getMaxHeight() - 1) {
                        continue;
                    }
                    Block b = center.getRelative(dx, dy, dz);
                    if (whitelist.contains(b.getType()) && !taken.contains(b) && plain(b)) {
                        plain.add(b);
                    }
                }
            }
        }
        List<Block> out = new ArrayList<>();
        ThreadLocalRandom random = ThreadLocalRandom.current();
        while (!plain.isEmpty() && out.size() < count) {
            Block b = plain.remove(random.nextInt(plain.size()));
            if (canLift(b, watcher)) {
                out.add(b);
            }
        }
        return out;
    }

    public boolean any(Shulker watcher, double radius, double minDistance, Collection<Block> taken) {
        return !pick(watcher, radius, minDistance, 1, taken).isEmpty();
    }
}
