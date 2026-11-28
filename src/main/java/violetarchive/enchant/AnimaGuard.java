package violetarchive.enchant;

import io.papermc.paper.block.TileStateInventoryHolder;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import org.bukkit.ExplosionResult;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.Container;
import org.bukkit.block.TileState;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Item;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPistonEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.persistence.PersistentDataType;
import violetarchive.Keys;
import violetarchive.fx.Signals;

/**
 * Keeps the Anima enchantment when a placed Anima box becomes an item. The
 * block does not store enchantments, so every removal path puts it back:
 * a player breaking it (drops are re-enchanted), explosions (the box is
 * taken out of the blast and dropped whole by this class), and pistons
 * (which would destroy a shulker box: pushes and pulls that touch an Anima
 * box are cancelled).
 */
public final class AnimaGuard implements Listener {
    private final AnimaService anima;

    public AnimaGuard(AnimaService anima) {
        this.anima = anima;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDrop(BlockDropItemEvent event) {
        if (!(event.getBlockState() instanceof TileState tile)
                || !tile.getPersistentDataContainer().has(Keys.ANIMA_OWNER, PersistentDataType.STRING)) {
            return;
        }
        Enchantment enchantment = ArchiveEnchants.anima();
        if (enchantment == null) {
            return;
        }
        for (Item item : event.getItems()) {
            ItemStack stack = item.getItemStack();
            if (Tag.SHULKER_BOXES.isTagged(stack.getType())) {
                stack.addUnsafeEnchantment(enchantment, 1);
                item.setItemStack(stack);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        rescue(event.blockList(), event.getExplosionResult());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        rescue(event.blockList(), event.getExplosionResult());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent event) {
        guard(event, event.getBlocks());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent event) {
        guard(event, event.getBlocks());
    }

    /** Removes Anima boxes from a blast and drops each one whole, still enchanted. Returns how many. */
    public int rescue(List<Block> blocks, ExplosionResult result) {
        if (result != ExplosionResult.DESTROY && result != ExplosionResult.DESTROY_WITH_DECAY) {
            return 0;
        }
        List<Block> boxes = new ArrayList<>();
        for (Iterator<Block> it = blocks.iterator(); it.hasNext(); ) {
            Block block = it.next();
            if (AnimaService.isAnima(block)) {
                it.remove();
                boxes.add(block);
            }
        }
        for (Block block : boxes) {
            dropWhole(block);
        }
        return boxes.size();
    }

    /** The block as the enchanted box item, removed from the world and dropped at its place. */
    public Item dropWhole(Block block) {
        ItemStack item = itemOf(block);
        if (block.getState(false) instanceof Container live) {
            live.getInventory().clear();
        }
        anima.forget(block);
        Location center = block.getLocation().add(0.5, 0.5, 0.5);
        block.setType(Material.AIR, false);
        Signals.arcane(center, 6);
        return block.getWorld().dropItemNaturally(center, item);
    }

    /**
     * What the box drops in vanilla (contents, name, lock, loot table), plus
     * the Anima enchantment. Falls back to copying the block state into a
     * fresh box item if the loot table gave nothing.
     */
    public static ItemStack itemOf(Block block) {
        ItemStack item = null;
        for (ItemStack drop : block.getDrops()) {
            if (Tag.SHULKER_BOXES.isTagged(drop.getType())) {
                item = drop;
                break;
            }
        }
        if (item == null) {
            item = new ItemStack(block.getType());
            BlockState state = block.getState();
            if (state instanceof TileStateInventoryHolder) {
                item.editMeta(BlockStateMeta.class, meta -> meta.setBlockState(state));
            }
        }
        Enchantment enchantment = ArchiveEnchants.anima();
        if (enchantment != null) {
            item.addUnsafeEnchantment(enchantment, 1);
        }
        return item;
    }

    /** Cancels a piston move if it would destroy an Anima box. Returns true when cancelled. */
    public boolean guard(BlockPistonEvent event, List<Block> moved) {
        BlockFace direction = event.getDirection();
        List<Block> touched = new ArrayList<>();
        touched.add(event.getBlock().getRelative(direction));
        for (Block block : moved) {
            touched.add(block);
            touched.add(block.getRelative(direction));
            touched.add(block.getRelative(direction.getOppositeFace()));
        }
        for (Block block : touched) {
            if (AnimaService.isAnima(block)) {
                event.setCancelled(true);
                Signals.refuse(block.getLocation().add(0.5, 1.05, 0.5));
                return true;
            }
        }
        return false;
    }
}
