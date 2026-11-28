package violetarchive.bound;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemLore;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemRarity;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.persistence.PersistentDataType;
import violetarchive.item.ArchiveItems;
import violetarchive.item.Translations;

/**
 * Death drops of the Bound (vanilla drops are replaced: no rotten flesh, no
 * totem) and the Custodian's Aegis item.
 */
final class BoundLoot {
    static final String AEGIS_TEXT = "item.violetarchive.custodians_aegis";
    private static final List<Enchantment> BOOKS = List.of(
            Enchantment.PROTECTION, Enchantment.UNBREAKING, Enchantment.SHARPNESS, Enchantment.POWER,
            Enchantment.FEATHER_FALLING, Enchantment.KNOCKBACK, Enchantment.EFFICIENCY);

    private BoundLoot() {
    }

    static void custodian(List<ItemStack> drops, BoundTuning.Custodian t, Random random) {
        drops.clear();
        int nuggets = t.nuggetsMin() + random.nextInt(t.nuggetsMax() - t.nuggetsMin() + 1);
        if (nuggets > 0) {
            drops.add(new ItemStack(Material.IRON_NUGGET, nuggets));
        }
        if (random.nextDouble() < t.ingotChance()) {
            drops.add(new ItemStack(Material.IRON_INGOT));
        }
        if (random.nextDouble() < t.shardChance()) {
            drops.add(ArchiveItems.resonantShard(1));
        }
        if (random.nextDouble() < t.aegisChance()) {
            drops.add(aegis());
        }
    }

    static void scribe(List<ItemStack> drops, BoundTuning.Scribe t, Random random) {
        drops.clear();
        if (random.nextDouble() < t.bookChance()) {
            if (random.nextInt(3) == 0) {
                ItemStack book = new ItemStack(Material.ENCHANTED_BOOK);
                Enchantment e = BOOKS.get(random.nextInt(BOOKS.size()));
                book.editMeta(EnchantmentStorageMeta.class, meta -> meta.addStoredEnchant(e, 1, true));
                drops.add(book);
            } else {
                drops.add(new ItemStack(Material.WRITABLE_BOOK));
            }
        }
        if (random.nextDouble() < t.shardChance()) {
            drops.add(ArchiveItems.resonantShard(1));
        }
    }

    /**
     * The Custodian's Aegis: a purple banner shield (vanilla blocking) that
     * throws a melee attacker back when it blocks a hit.
     */
    static ItemStack aegis() {
        ItemStack stack = Dresser.bannerShield();
        stack.setData(DataComponentTypes.ITEM_NAME, Component.text(Translations.plain(AEGIS_TEXT, Locale.US)));
        stack.setData(DataComponentTypes.LORE, ItemLore.lore(List.of(
                Component.text(Translations.plain(AEGIS_TEXT + ".lore", Locale.US), NamedTextColor.GRAY)
                        .decoration(TextDecoration.ITALIC, false))));
        stack.setData(DataComponentTypes.RARITY, ItemRarity.RARE);
        stack.editPersistentDataContainer(pdc -> pdc.set(BoundKeys.AEGIS, PersistentDataType.BYTE, (byte) 1));
        return stack;
    }

    static boolean isAegis(ItemStack stack) {
        return stack != null && !stack.isEmpty() && stack.getType() == Material.SHIELD
                && stack.getPersistentDataContainer().has(BoundKeys.AEGIS, PersistentDataType.BYTE);
    }
}
