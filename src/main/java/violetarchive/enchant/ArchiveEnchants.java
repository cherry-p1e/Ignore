package violetarchive.enchant;

import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.inventory.meta.ItemMeta;

/**
 * Looks up Vindicta, Ration, and Anima after bootstrap has registered them.
 * This class does not register enchantments.
 */
public final class ArchiveEnchants {
    public static final NamespacedKey VINDICTA = new NamespacedKey("violetarchive", "vindicta");
    public static final NamespacedKey RATION = new NamespacedKey("violetarchive", "ration");
    public static final NamespacedKey ANIMA = new NamespacedKey("violetarchive", "anima");

    private ArchiveEnchants() {
    }

    public static Enchantment vindicta() {
        return Registry.ENCHANTMENT.get(VINDICTA);
    }

    public static Enchantment ration() {
        return Registry.ENCHANTMENT.get(RATION);
    }

    public static Enchantment anima() {
        return Registry.ENCHANTMENT.get(ANIMA);
    }

    /** True if the item itself carries the enchantment (not a stored book). */
    public static boolean has(ItemStack stack, NamespacedKey key) {
        Enchantment enchantment = Registry.ENCHANTMENT.get(key);
        if (enchantment == null || stack == null || stack.getType().isAir()) {
            return false;
        }
        ItemMeta meta = stack.getItemMeta();
        return meta != null && meta.hasEnchant(enchantment);
    }

    /** An enchanted book storing the enchantment at level 1. */
    public static ItemStack storedBook(Enchantment enchantment) {
        ItemStack book = new ItemStack(Material.ENCHANTED_BOOK);
        book.editMeta(EnchantmentStorageMeta.class, meta -> meta.addStoredEnchant(enchantment, 1, true));
        return book;
    }

    /** True for an enchanted book storing any of the three archive enchantments. */
    public static boolean isArchiveBook(ItemStack stack) {
        if (stack == null || stack.getType() != Material.ENCHANTED_BOOK
                || !(stack.getItemMeta() instanceof EnchantmentStorageMeta meta)) {
            return false;
        }
        for (NamespacedKey key : new NamespacedKey[] {VINDICTA, RATION, ANIMA}) {
            Enchantment enchantment = Registry.ENCHANTMENT.get(key);
            if (enchantment != null && meta.hasStoredEnchant(enchantment)) {
                return true;
            }
        }
        return false;
    }
}
