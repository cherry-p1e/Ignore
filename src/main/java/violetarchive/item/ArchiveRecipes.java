package violetarchive.item;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.bukkit.Bukkit;
import org.bukkit.Keyed;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Recipe;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.ShapelessRecipe;
import org.bukkit.inventory.recipe.CraftingBookCategory;
import violetarchive.enchant.ArchiveEnchants;

/**
 * The two archive recipes and their discovery.
 *
 * <p>Ration book = book + 2 Resonant Shards + golden carrot; Anima book =
 * book + 2 Resonant Shards + ender pearl. Both are shapeless and fit the
 * 2x2 inventory grid.
 *
 * <p>Matching: a rendered shard differs from a neutral one only in its
 * name and lore, and that text is generated from fixed string tables (see
 * {@link ArchiveItems#shardText}). The shard ingredient is therefore an
 * exact choice listing one shard per shipped language; any locale without
 * its own table renders English, which is the neutral form. Plain paper can
 * never match, so taking the result can never consume the wrong item.
 *
 * <p>The recipes are unlocked (recipe-book toast) the first time a player
 * picks up, clicks or crafts with a shard, and on join if they own one.
 */
public final class ArchiveRecipes implements Listener {
    public static final NamespacedKey RATION_BOOK = new NamespacedKey("violetarchive", "ration_book");
    public static final NamespacedKey ANIMA_BOOK = new NamespacedKey("violetarchive", "anima_book");
    public static final List<NamespacedKey> KEYS = List.of(RATION_BOOK, ANIMA_BOOK);

    /** Adds both recipes (replacing older copies). Returns the number added. */
    public int register() {
        int added = 0;
        added += add(RATION_BOOK, ArchiveEnchants.ration(), Material.GOLDEN_CARROT) ? 1 : 0;
        added += add(ANIMA_BOOK, ArchiveEnchants.anima(), Material.ENDER_PEARL) ? 1 : 0;
        return added;
    }

    public void unregister() {
        for (NamespacedKey key : KEYS) {
            Bukkit.removeRecipe(key, false);
        }
    }

    /** True if the recipe is one of the archive recipes. */
    public static boolean isArchive(Recipe recipe) {
        return recipe instanceof Keyed keyed && KEYS.contains(keyed.getKey());
    }

    /** The shard ingredient: one exact shard per shipped language. */
    public static RecipeChoice shardChoice() {
        List<ItemStack> variants = new ArrayList<>();
        for (Locale locale : Translations.renderedLocales()) {
            ItemStack shard = ArchiveItems.resonantShard(locale);
            if (variants.stream().noneMatch(shard::isSimilar)) {
                variants.add(shard);
            }
        }
        return new RecipeChoice.ExactChoice(variants);
    }

    private static boolean add(NamespacedKey key, Enchantment stored, Material catalyst) {
        if (stored == null) {
            return false;
        }
        Bukkit.removeRecipe(key, false);
        ShapelessRecipe recipe = new ShapelessRecipe(key, ArchiveEnchants.storedBook(stored));
        recipe.addIngredient(Material.BOOK);
        recipe.addIngredient(shardChoice());
        recipe.addIngredient(shardChoice());
        recipe.addIngredient(catalyst);
        recipe.setCategory(CraftingBookCategory.MISC);
        return Bukkit.addRecipe(recipe, true);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        for (ItemStack stack : player.getInventory().getContents()) {
            if (ArchiveItems.isResonantShard(stack)) {
                discover(player);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        if (event.getEntity() instanceof Player player && ArchiveItems.isResonantShard(event.getItem().getItemStack())) {
            discover(player);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onClick(InventoryClickEvent event) {
        if (event.getWhoClicked() instanceof Player player
                && (ArchiveItems.isResonantShard(event.getCurrentItem())
                || ArchiveItems.isResonantShard(event.getCursor()))) {
            discover(player);
        }
    }

    /** Unlocks both recipes; vanilla shows the toast only for newly learned ones. */
    public static void discover(Player player) {
        for (NamespacedKey key : KEYS) {
            if (!player.hasDiscoveredRecipe(key) && Bukkit.getRecipe(key) != null) {
                player.discoverRecipe(key);
            }
        }
    }
}
