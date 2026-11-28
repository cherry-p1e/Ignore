package violetarchive.structure;

import io.papermc.paper.event.block.BlockLockCheckEvent;
import java.util.List;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.DoubleChest;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import violetarchive.item.ArchiveItems;

/**
 * What a seal does in the world.
 *
 * <ul>
 *   <li>It cannot be mined, blown up, changed by mobs, or emptied by hoppers
 *       and hopper minecarts.</li>
 *   <li>The matching key in either hand opens it once: the vanilla lock check
 *       is allowed, the seal shatters for good (lock component and
 *       {@code lock_id} removed, one key spent) and the normal chest opening
 *       continues. Any other item keeps the vanilla "locked" denial; holding a
 *       key cut for a different seal adds a small refusal.</li>
 * </ul>
 */
public final class SealListener implements Listener {
    /** Which hand held the matching key. */
    public enum Hand { NONE, MAIN, OFF }

    private final SealRegistry registry;

    public SealListener(SealRegistry registry) {
        this.registry = registry;
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.LOW)
    public void onBreak(BlockBreakEvent event) {
        if (Seals.lockId(event.getBlock()) == null) {
            return;
        }
        event.setCancelled(true);
        SealFx.holds(event.getBlock().getLocation().add(0.5, 0.9, 0.5));
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGH)
    public void onBlockExplode(BlockExplodeEvent event) {
        shield(event.blockList());
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGH)
    public void onEntityExplode(EntityExplodeEvent event) {
        shield(event.blockList());
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.LOW)
    public void onEntityChangeBlock(EntityChangeBlockEvent event) {
        if (Seals.lockId(event.getBlock()) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.LOW)
    public void onHopper(InventoryMoveItemEvent event) {
        if (sealedInventory(event.getSource())) {
            event.setCancelled(true);
        }
    }

    /**
     * Chest menus ask this right before they open. The matching key is let
     * through and spent; every other case keeps the vanilla result.
     */
    @EventHandler(priority = EventPriority.NORMAL)
    public void onLockCheck(BlockLockCheckEvent event) {
        Block block = event.getBlock();
        UUID lockId = Seals.lockId(block);
        Player player = event.getPlayer();
        if (lockId == null || player == null) {
            return;
        }
        PlayerInventory inventory = player.getInventory();
        Hand hand = matchingHand(lockId, inventory.getItemInMainHand(), inventory.getItemInOffHand());
        if (hand == Hand.NONE) {
            if (ArchiveItems.isKey(inventory.getItemInMainHand()) || ArchiveItems.isKey(inventory.getItemInOffHand())) {
                SealFx.holds(block.getLocation().add(0.5, 1.0, 0.5));
            }
            return;
        }
        event.setResult(Event.Result.ALLOW);
        ItemStack key = hand == Hand.MAIN ? inventory.getItemInMainHand() : inventory.getItemInOffHand();
        breakSeal(block, key);
        if (hand == Hand.MAIN) {
            inventory.setItemInMainHand(key.getAmount() <= 0 ? null : key);
        } else {
            inventory.setItemInOffHand(key.getAmount() <= 0 ? null : key);
        }
    }

    /** Which hand holds the key for {@code lockId}. Main hand wins. */
    public static Hand matchingHand(UUID lockId, ItemStack main, ItemStack off) {
        if (ArchiveItems.isKeyFor(main, lockId)) {
            return Hand.MAIN;
        }
        if (ArchiveItems.isKeyFor(off, lockId)) {
            return Hand.OFF;
        }
        return Hand.NONE;
    }

    /**
     * Breaks the seal for good and spends one key from {@code key} (the stack is
     * shrunk in place). Returns false when the block was not sealed.
     */
    public boolean breakSeal(Block block, ItemStack key) {
        UUID lockId = Seals.lockId(block);
        if (lockId == null || !Seals.unseal(block)) {
            return false;
        }
        if (key != null) {
            key.subtract();
        }
        registry.erase(block.getWorld(), lockId);
        registry.refresh(block);
        SealFx.shatter(block.getLocation().add(0.5, 1.0, 0.5));
        return true;
    }

    /** Removes sealed chests from an explosion's block list. */
    public static void shield(List<Block> blocks) {
        blocks.removeIf(block -> block.getType() == Material.CHEST && Seals.lockId(block) != null);
    }

    /** True when the inventory belongs to a sealed chest (either half of a double chest). */
    public static boolean sealedInventory(Inventory inventory) {
        InventoryHolder holder = inventory.getHolder(false);
        if (holder instanceof DoubleChest pair) {
            return sealedHolder(pair.getLeftSide(false)) || sealedHolder(pair.getRightSide(false));
        }
        return sealedHolder(holder);
    }

    private static boolean sealedHolder(InventoryHolder holder) {
        return holder instanceof BlockState state && state.getType() == Material.CHEST
                && Seals.lockId(state.getBlock()) != null;
    }

    /** One shared timer: faint motes over every sealed chest a player stands near. */
    public void glow(double range) {
        double rangeSquared = range * range;
        for (SealRegistry.Spot spot : registry.loadedSpots()) {
            if (spot.lockId() == null) {
                continue;
            }
            World world = spot.world();
            Location top = new Location(world, spot.x() + 0.5, spot.y() + 1.15, spot.z() + 0.5);
            for (Player player : world.getPlayers()) {
                if (player.getLocation().distanceSquared(top) <= rangeSquared) {
                    SealFx.glow(top);
                    break;
                }
            }
        }
    }
}
