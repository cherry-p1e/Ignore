package violetarchive.item;

import com.destroystokyo.paper.event.inventory.PrepareResultEvent;
import io.papermc.paper.event.player.PlayerPurchaseEvent;
import org.bukkit.block.BlockState;
import org.bukkit.block.Container;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.CrafterCraftEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Recipe;
import violetarchive.fx.Signals;

/**
 * A Resonant Shard is paper underneath. This keeps every vanilla use of
 * paper from eating one: crafting (book, map, firework...), the crafter,
 * anvil / smithing / grindstone / cartography / loom / stonecutter results,
 * and villager trades that ask for paper. Only the archive recipes accept it.
 */
public final class ShardGuard implements Listener {

    /** True when a crafting result must be cancelled: a shard is in the grid of a non-archive recipe. */
    public static boolean blocks(ItemStack[] matrix, Recipe recipe) {
        return containsShard(matrix) && !ArchiveRecipes.isArchive(recipe);
    }

    public static boolean containsShard(ItemStack[] items) {
        if (items == null) {
            return false;
        }
        for (ItemStack stack : items) {
            if (ArchiveItems.isResonantShard(stack)) {
                return true;
            }
        }
        return false;
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPrepareCraft(PrepareItemCraftEvent event) {
        ItemStack[] matrix = event.getInventory().getMatrix();
        if (!containsShard(matrix)) {
            return;
        }
        for (HumanEntity viewer : event.getViewers()) {
            if (viewer instanceof Player player) {
                ArchiveRecipes.discover(player);
            }
        }
        if (blocks(matrix, event.getRecipe())) {
            event.getInventory().setResult(null);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCrafter(CrafterCraftEvent event) {
        if (ArchiveRecipes.isArchive(event.getRecipe())) {
            return;
        }
        BlockState state = event.getBlock().getState(false);
        if (state instanceof Container container && containsShard(container.getInventory().getContents())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPrepareResult(PrepareResultEvent event) {
        Inventory top = event.getView().getTopInventory();
        if (containsShard(top.getContents())) {
            event.setResult(null);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPurchase(PlayerPurchaseEvent event) {
        Inventory top = event.getPlayer().getOpenInventory().getTopInventory();
        if (top.getType() != InventoryType.MERCHANT) {
            return;
        }
        if (ArchiveItems.isResonantShard(top.getItem(0)) || ArchiveItems.isResonantShard(top.getItem(1))) {
            event.setCancelled(true);
            Signals.refuse(event.getPlayer().getLocation().add(0, 1, 0));
        }
    }
}
