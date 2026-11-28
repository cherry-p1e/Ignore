package violetarchive.item;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerAttemptPickupItemEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerLocaleChangeEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Renders item text (blade, key, Resonant Shard) for the player who holds
 * it, and puts it back to its neutral form when the item leaves them: blade
 * and key lose their name, a shard returns to its English text. Also merges
 * shard stacks that only differed by language, and upgrades old blades.
 */
public final class MarkedItems implements Listener {
    private final JavaPlugin plugin;
    private final Translations translations;
    private final Set<UUID> queued = new HashSet<>();

    public MarkedItems(JavaPlugin plugin, Translations translations) {
        this.plugin = plugin;
        this.translations = translations;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        refresh(event.getPlayer());
    }

    @EventHandler
    public void onLocale(PlayerLocaleChangeEvent event) {
        queue(event.getPlayer());
    }

    /**
     * Renders a shard on the ground for the picker just before vanilla merges
     * it into their inventory, so it joins their existing stack. Only when it
     * will be picked up whole; otherwise the rest stays neutral on the ground.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onAttemptPickup(PlayerAttemptPickupItemEvent event) {
        if (event.getRemaining() > 0) {
            return;
        }
        ItemStack stack = event.getItem().getItemStack();
        if (ArchiveItems.isResonantShard(stack)) {
            ArchiveItems.render(stack, event.getPlayer().locale(), translations);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        if (event.getEntity() instanceof Player player) {
            queue(player);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        queue(player);
        clearForeignLater(player, event.getView().getTopInventory());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDrag(InventoryDragEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        queue(player);
        clearForeignLater(player, event.getView().getTopInventory());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onClose(InventoryCloseEvent event) {
        if (event.getPlayer() instanceof Player player) {
            queue(player);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSwap(PlayerSwapHandItemsEvent event) {
        queue(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHeld(PlayerItemHeldEvent event) {
        queue(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        clearEntity(event.getItemDrop());
        queue(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSpawn(ItemSpawnEvent event) {
        clearEntity(event.getEntity());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(InventoryMoveItemEvent event) {
        ItemStack stack = event.getItem();
        if (!ArchiveItems.isRendered(stack)) {
            return;
        }
        ItemStack copy = stack.clone();
        if (ArchiveItems.clearDisplay(copy)) {
            event.setItem(copy);
        }
    }

    /** Re-render one player's inventory next tick (at most one pending task per player). */
    public void queue(Player player) {
        if (!queued.add(player.getUniqueId())) {
            return;
        }
        Bukkit.getScheduler().runTask(plugin, () -> {
            queued.remove(player.getUniqueId());
            if (player.isOnline()) {
                refresh(player);
            }
        });
    }

    /** Renders every marked item a player holds for their locale, now. */
    public void refresh(Player player) {
        Locale locale = player.locale();
        PlayerInventory inventory = player.getInventory();
        boolean shards = renderInventory(inventory, locale);
        if (shards) {
            mergeShards(inventory);
        }
        ItemStack cursor = player.getItemOnCursor();
        if (ArchiveItems.isRendered(cursor) && ArchiveItems.render(cursor, locale, translations)) {
            player.setItemOnCursor(cursor);
        }
        if (player.getOpenInventory().getType() == InventoryType.CRAFTING) {
            renderInventory(player.getOpenInventory().getTopInventory(), locale);
        }
    }

    /** Returns true if the inventory holds at least one Resonant Shard. */
    private boolean renderInventory(Inventory inventory, Locale locale) {
        boolean shards = false;
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (!ArchiveItems.isRendered(stack)) {
                continue;
            }
            shards |= ArchiveItems.isResonantShard(stack);
            if (ArchiveItems.render(stack, locale, translations)) {
                inventory.setItem(slot, stack);
            }
        }
        return shards;
    }

    /**
     * Folds shard stacks in the main inventory (slots 0-35) into the first
     * matching stack with room. After a language change or a pickup that
     * landed in a fresh slot, the player ends up with one stack again.
     */
    static void mergeShards(Inventory inventory) {
        int size = Math.min(36, inventory.getSize());
        for (int slot = 0; slot < size; slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (!ArchiveItems.isResonantShard(stack)) {
                continue;
            }
            for (int earlier = 0; earlier < slot && stack.getAmount() > 0; earlier++) {
                ItemStack target = inventory.getItem(earlier);
                if (target == null || !target.isSimilar(stack)) {
                    continue;
                }
                int room = target.getMaxStackSize() - target.getAmount();
                if (room <= 0) {
                    continue;
                }
                int moved = Math.min(room, stack.getAmount());
                target.setAmount(target.getAmount() + moved);
                inventory.setItem(earlier, target);
                stack.setAmount(stack.getAmount() - moved);
            }
            inventory.setItem(slot, stack.getAmount() <= 0 ? null : stack);
        }
    }

    private void clearForeignLater(Player player, Inventory inventory) {
        if (inventory == null || isOwn(inventory, player)) {
            return;
        }
        Bukkit.getScheduler().runTask(plugin, () -> clearMarked(inventory));
    }

    private static void clearMarked(Inventory inventory) {
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (ArchiveItems.isRendered(stack) && ArchiveItems.clearDisplay(stack)) {
                inventory.setItem(slot, stack);
            }
        }
    }

    private static void clearEntity(Item item) {
        ItemStack stack = item.getItemStack();
        if (ArchiveItems.isRendered(stack) && ArchiveItems.clearDisplay(stack)) {
            item.setItemStack(stack);
        }
    }

    private static boolean isOwn(Inventory inventory, Player player) {
        if (inventory.equals(player.getInventory())) {
            return true;
        }
        InventoryType type = inventory.getType();
        return type == InventoryType.PLAYER || type == InventoryType.CRAFTING;
    }
}
