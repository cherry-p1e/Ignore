package violetarchive.enchant;

import io.papermc.paper.block.TileStateInventoryHolder;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.Tag;
import org.bukkit.block.BlockState;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BlockStateMeta;

/**
 * Editable contents of a shulker-box item. Read it, change {@link #inventory},
 * then {@link #write} it back into the same item stack.
 */
public final class RationBox {
    private final ItemStack box;
    private final BlockStateMeta meta;
    private final TileStateInventoryHolder holder;
    private final Inventory inventory;

    private RationBox(ItemStack box, BlockStateMeta meta, TileStateInventoryHolder holder) {
        this.box = box;
        this.meta = meta;
        this.holder = holder;
        this.inventory = holder.getSnapshotInventory();
    }

    /** The box contents, or null if the item is not a shulker box. */
    public static RationBox read(ItemStack box) {
        if (box == null || !Tag.SHULKER_BOXES.isTagged(box.getType())) {
            return null;
        }
        if (!(box.getItemMeta() instanceof BlockStateMeta meta)) {
            return null;
        }
        if (!(meta.getBlockState() instanceof TileStateInventoryHolder holder)) {
            return null;
        }
        return new RationBox(box, meta, holder);
    }

    public Inventory inventory() {
        return inventory;
    }

    /** Stores the edited contents in the item and returns it. */
    public ItemStack write() {
        meta.setBlockState((BlockState) holder);
        box.setItemMeta(meta);
        return box;
    }

    /**
     * Uses up one item from {@code slot}. Its remainder (bowl, bottle, bucket)
     * takes the freed slot or goes into the box; whatever does not fit is
     * returned so the caller can drop it at the player's feet.
     */
    public List<ItemStack> takeOne(int slot) {
        List<ItemStack> overflow = new ArrayList<>();
        ItemStack stack = inventory.getItem(slot);
        if (stack == null || stack.getType().isAir()) {
            return overflow;
        }
        ItemStack remainder = RationMeal.remainder(stack);
        if (stack.getAmount() <= 1) {
            inventory.setItem(slot, remainder);
            return overflow;
        }
        stack.setAmount(stack.getAmount() - 1);
        inventory.setItem(slot, stack);
        if (remainder != null) {
            overflow.addAll(inventory.addItem(remainder).values());
        }
        return overflow;
    }
}
