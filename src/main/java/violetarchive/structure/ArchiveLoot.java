package violetarchive.structure;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;
import java.util.logging.Logger;
import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.world.LootGenerateEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import violetarchive.enchant.ArchiveEnchants;
import violetarchive.item.ArchiveItems;

/**
 * Plugin-side loot that a datapack cannot express (custom items and the
 * code-registered archive enchantments):
 *
 * <ul>
 *   <li>library vault: always the Watcher's Blade and one archive book
 *       (weighted Ration / Anima / Vindicta);</li>
 *   <li>tower chest: a chance of a Vindicta book;</li>
 *   <li>vanilla End City treasure: a small chance of a Ration or Anima book.</li>
 * </ul>
 */
public final class ArchiveLoot implements Listener {
    public static final String END_CITY = "minecraft:chests/end_city_treasure";

    private final Supplier<StructureConfig> config;
    private final Logger logger;

    public ArchiveLoot(Supplier<StructureConfig> config, Logger logger) {
        this.config = config;
        this.logger = logger;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onLoot(LootGenerateEvent event) {
        if (event.getLootTable() == null) {
            return;
        }
        String key = event.getLootTable().getKey().toString();
        StructureConfig numbers = config.get();
        ThreadLocalRandom random = ThreadLocalRandom.current();
        List<ItemStack> extra = new ArrayList<>();
        if (ArchiveKind.LIBRARY.lootTable().equals(key)) {
            if (event.getLoot().stream().noneMatch(ArchiveItems::isBlade)) {
                extra.add(ArchiveItems.blade());
            }
            BookRoll.Book book = BookRoll.pick(random.nextDouble(),
                    numbers.rationWeight(), numbers.animaWeight(), numbers.vindictaWeight());
            addBook(extra, book);
        } else if (ArchiveKind.TOWER.lootTable().equals(key)) {
            if (random.nextDouble() < numbers.towerVindictaChance()) {
                addBook(extra, BookRoll.Book.VINDICTA);
            }
        } else if (END_CITY.equals(key)) {
            if (random.nextDouble() < numbers.endCityBookChance()) {
                addBook(extra, random.nextBoolean() ? BookRoll.Book.RATION : BookRoll.Book.ANIMA);
            }
        }
        if (extra.isEmpty()) {
            return;
        }
        List<ItemStack> loot = new ArrayList<>(event.getLoot());
        loot.addAll(extra);
        event.setLoot(loot);
    }

    private void addBook(List<ItemStack> loot, BookRoll.Book book) {
        if (book == null) {
            return;
        }
        ItemStack stack = book(book);
        if (stack == null) {
            logger.warning("violetarchive:" + book.name().toLowerCase() + " is not registered; the book was not added");
            return;
        }
        loot.add(stack);
    }

    /** An enchanted book holding one archive enchantment at level 1, or null if it is not registered. */
    public static ItemStack book(BookRoll.Book book) {
        Enchantment enchantment = enchantment(book);
        if (enchantment == null) {
            return null;
        }
        ItemStack stack = new ItemStack(Material.ENCHANTED_BOOK);
        stack.editMeta(EnchantmentStorageMeta.class, meta -> meta.addStoredEnchant(enchantment, 1, true));
        return stack;
    }

    /** Which archive enchantment a book stores, or null. */
    public static BookRoll.Book bookOf(ItemStack stack) {
        if (stack == null || !(stack.getItemMeta() instanceof EnchantmentStorageMeta meta)) {
            return null;
        }
        for (BookRoll.Book book : BookRoll.Book.values()) {
            Enchantment enchantment = enchantment(book);
            if (enchantment != null && meta.hasStoredEnchant(enchantment)) {
                return book;
            }
        }
        return null;
    }

    /** Registry lookup ({@code violetarchive:ration/anima/vindicta}). */
    public static Enchantment enchantment(BookRoll.Book book) {
        return switch (book) {
            case RATION -> ArchiveEnchants.ration();
            case ANIMA -> ArchiveEnchants.anima();
            case VINDICTA -> ArchiveEnchants.vindicta();
        };
    }
}
