package violetarchive.enchant;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.PotionContents;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.potion.PotionEffectTypeCategory;
import org.bukkit.potion.PotionType;
import violetarchive.item.ItemSettings;

/**
 * A carried Ration box feeds its carrier: at most one item per check.
 *
 * <p>Order of a check: at low health or with a harmful effect, drink one
 * fitting potion (healing only at low health; other beneficial potions only
 * when the effect is missing), else milk against a harmful effect. Then food
 * as {@link RationChoice} decides (no harmful food, golden apples only at
 * low health, no wasted hunger unless starving). Creative, spectator and
 * dead players are skipped, and so is anyone with a shulker box open.
 */
public final class RationService implements Listener {
    private final JavaPlugin plugin;
    private final Set<UUID> carriers = new HashSet<>();
    private final Set<UUID> queued = new HashSet<>();

    public RationService(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    /** Re-checks whether the player carries a Ration box now. */
    public void notice(Player player) {
        if (player != null && player.isOnline()) {
            refresh(player);
        }
    }

    public void tick() {
        for (UUID id : new ArrayList<>(carriers)) {
            Player player = Bukkit.getPlayer(id);
            if (player == null || !player.isOnline() || !hasRation(player)) {
                carriers.remove(id);
                continue;
            }
            feed(player);
        }
    }

    /** One check for one player. Returns what it did ("drink", "eat", "milk") or null. */
    public String feed(Player player) {
        if (player.isDead() || player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) {
            return null;
        }
        if (player.getOpenInventory().getType() == InventoryType.SHULKER_BOX) {
            return null;
        }
        ItemSettings settings = ItemSettings.current();
        boolean lowHealth = player.getHealth() <= maxHealth(player) * settings.lowHealthFraction();
        boolean harmful = hasHarmfulEffect(player);
        if ((lowHealth || harmful) && drinkPotion(player, lowHealth)) {
            return "drink";
        }
        if (harmful && drinkMilk(player)) {
            return "milk";
        }
        return eat(player, lowHealth, settings.starvingFoodLevel()) ? "eat" : null;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        refresh(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        carriers.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        if (event.getEntity() instanceof Player player) {
            queue(player);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        queue(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onClick(InventoryClickEvent event) {
        if (event.getWhoClicked() instanceof Player player) {
            queue(player);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDrag(InventoryDragEvent event) {
        if (event.getWhoClicked() instanceof Player player) {
            queue(player);
        }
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

    public int carrierCount() {
        return carriers.size();
    }

    private void queue(Player player) {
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

    private void refresh(Player player) {
        if (hasRation(player)) {
            carriers.add(player.getUniqueId());
        } else {
            carriers.remove(player.getUniqueId());
        }
    }

    private boolean drinkPotion(Player player, boolean lowHealth) {
        for (int boxSlot : rationSlots(player)) {
            RationBox box = RationBox.read(player.getInventory().getItem(boxSlot));
            if (box == null) {
                continue;
            }
            Inventory inventory = box.inventory();
            for (int slot = 0; slot < inventory.getSize(); slot++) {
                ItemStack stack = inventory.getItem(slot);
                if (stack == null || stack.getType() != Material.POTION) {
                    continue;
                }
                PotionContents contents = stack.getData(DataComponentTypes.POTION_CONTENTS);
                if (contents == null || !qualifies(player, contents, lowHealth)) {
                    continue;
                }
                ItemStack used = stack.asOne();
                List<ItemStack> overflow = box.takeOne(slot);
                player.getInventory().setItem(boxSlot, box.write());
                for (PotionEffect effect : contents.allEffects()) {
                    player.addPotionEffect(effect);
                }
                RationMeal.feedback(player, used);
                drop(player, overflow);
                return true;
            }
        }
        return false;
    }

    private boolean drinkMilk(Player player) {
        for (int boxSlot : rationSlots(player)) {
            RationBox box = RationBox.read(player.getInventory().getItem(boxSlot));
            if (box == null) {
                continue;
            }
            Inventory inventory = box.inventory();
            for (int slot = 0; slot < inventory.getSize(); slot++) {
                ItemStack stack = inventory.getItem(slot);
                if (stack == null || stack.getType() != Material.MILK_BUCKET) {
                    continue;
                }
                ItemStack used = stack.asOne();
                List<ItemStack> overflow = box.takeOne(slot);
                player.getInventory().setItem(boxSlot, box.write());
                if (used.hasData(DataComponentTypes.CONSUMABLE)) {
                    RationMeal.apply(player, used);
                } else {
                    player.clearActivePotionEffects();
                }
                RationMeal.feedback(player, used);
                drop(player, overflow);
                return true;
            }
        }
        return false;
    }

    private boolean eat(Player player, boolean lowHealth, int starving) {
        List<int[]> where = new ArrayList<>();
        List<RationChoice.Food> foods = new ArrayList<>();
        for (int boxSlot : rationSlots(player)) {
            RationBox box = RationBox.read(player.getInventory().getItem(boxSlot));
            if (box == null) {
                continue;
            }
            Inventory inventory = box.inventory();
            for (int slot = 0; slot < inventory.getSize(); slot++) {
                RationChoice.Food food = RationMeal.food(inventory.getItem(slot));
                if (food != null) {
                    where.add(new int[] {boxSlot, slot});
                    foods.add(food);
                }
            }
        }
        int choice = RationChoice.choose(player.getFoodLevel(), lowHealth, starving, foods);
        if (choice < 0) {
            return false;
        }
        int boxSlot = where.get(choice)[0];
        int slot = where.get(choice)[1];
        RationBox box = RationBox.read(player.getInventory().getItem(boxSlot));
        ItemStack used = box.inventory().getItem(slot).asOne();
        List<ItemStack> overflow = box.takeOne(slot);
        player.getInventory().setItem(boxSlot, box.write());
        RationMeal.apply(player, used);
        RationMeal.feedback(player, used);
        drop(player, overflow);
        return true;
    }

    private static void drop(Player player, List<ItemStack> items) {
        for (ItemStack item : items) {
            player.getWorld().dropItem(player.getLocation(), item);
        }
    }

    private static boolean qualifies(Player player, PotionContents contents, boolean lowHealth) {
        boolean harmfulEffect = false;
        boolean beneficial = false;
        boolean already = false;
        boolean instantHeal = contents.potion() == PotionType.HEALING || contents.potion() == PotionType.STRONG_HEALING;
        for (PotionEffect effect : contents.allEffects()) {
            if (effect.getType().equals(PotionEffectType.INSTANT_HEALTH)) {
                instantHeal = true;
            }
            if (effect.getType().getCategory() == PotionEffectTypeCategory.HARMFUL) {
                harmfulEffect = true;
            }
            if (effect.getType().getCategory() == PotionEffectTypeCategory.BENEFICIAL) {
                beneficial = true;
            }
            if (!effect.getType().isInstant() && player.hasPotionEffect(effect.getType())) {
                already = true;
            }
        }
        if (harmfulEffect) {
            return false;
        }
        if (instantHeal) {
            return lowHealth;
        }
        return beneficial && !already;
    }

    private static double maxHealth(Player player) {
        AttributeInstance attribute = player.getAttribute(Attribute.MAX_HEALTH);
        return attribute == null ? 20 : attribute.getValue();
    }

    private static boolean hasHarmfulEffect(Player player) {
        for (PotionEffect effect : player.getActivePotionEffects()) {
            if (effect.getType().getCategory() == PotionEffectTypeCategory.HARMFUL) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasRation(Player player) {
        return !rationSlots(player).isEmpty();
    }

    private static List<Integer> rationSlots(Player player) {
        List<Integer> slots = new ArrayList<>();
        Inventory inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (stack != null && Tag.SHULKER_BOXES.isTagged(stack.getType())
                    && ArchiveEnchants.has(stack, ArchiveEnchants.RATION)) {
                slots.add(slot);
            }
        }
        return slots;
    }
}
