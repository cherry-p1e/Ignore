package violetarchive.item;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.BlocksAttacks;
import io.papermc.paper.datacomponent.item.ItemLore;
import io.papermc.paper.datacomponent.item.blocksattacks.DamageReduction;
import io.papermc.paper.datacomponent.item.blocksattacks.ItemDamageFunction;
import io.papermc.paper.registry.keys.tags.DamageTypeTagKeys;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.inventory.ItemRarity;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import violetarchive.Keys;

/**
 * Factories and checks for the archive's marked items. Identity is always the
 * persistent data mark, never the name.
 *
 * <ul>
 *   <li>Watcher's Blade: a diamond sword that blocks like a shield
 *       ({@code blocks_attacks}); the perfect parry lives in {@link BladeParry}.</li>
 *   <li>Archive Key / lock template: amethyst shards carrying a lock id.</li>
 *   <li>Resonant Shard: a paper item that looks like a glinting amethyst shard.</li>
 * </ul>
 */
public final class ArchiveItems {
    static final String BLADE_TEXT = "item.violetarchive.watchers_blade";
    static final String KEY_TEXT = "item.violetarchive.archive_key";
    static final String SHARD_TEXT = "item.violetarchive.resonant_shard";
    /** Bumped when the rendered blade/key text gains lines, so old renders are redone. */
    private static final String RENDER_VERSION = ":2";

    private ArchiveItems() {
    }

    /** A Watcher's Blade: marked diamond sword with shield-like blocking. */
    public static ItemStack blade() {
        ItemStack stack = new ItemStack(Material.DIAMOND_SWORD);
        stack.editPersistentDataContainer(container ->
                container.set(Keys.WATCHERS_BLADE, PersistentDataType.BYTE, (byte) 1));
        equipBlade(stack);
        return stack;
    }

    /**
     * Gives an older blade (a plain marked diamond sword) its blocking
     * component. Returns true when the stack changed.
     */
    public static boolean upgradeBlade(ItemStack stack) {
        if (!isBlade(stack) || stack.hasData(DataComponentTypes.BLOCKS_ATTACKS)) {
            return false;
        }
        equipBlade(stack);
        return true;
    }

    private static void equipBlade(ItemStack stack) {
        BlocksAttacks.Builder builder = BlocksAttacks.blocksAttacks()
                .blockDelaySeconds(ItemSettings.current().blockDelaySeconds())
                .disableCooldownScale(1f)
                .addDamageReduction(DamageReduction.damageReduction()
                        .horizontalBlockingAngle(90f)
                        .base(0f)
                        .factor(1f)
                        .build())
                .itemDamage(ItemDamageFunction.itemDamageFunction()
                        .threshold(3f)
                        .base(1f)
                        .factor(1f)
                        .build())
                .blockSound(Key.key("minecraft", "item.shield.block"))
                .disableSound(Key.key("minecraft", "item.shield.break"));
        try {
            builder.bypassedBy(Registry.DAMAGE_TYPE.getTag(DamageTypeTagKeys.BYPASSES_SHIELD));
        } catch (RuntimeException missingTag) {
            // Without the tag nothing bypasses the block; still a working blade.
        }
        stack.setData(DataComponentTypes.BLOCKS_ATTACKS, builder.build());
    }

    /**
     * A key that stores only its lock id. {@link #render} adds the visible name
     * later. The chest lock item never receives that name.
     */
    public static ItemStack key(UUID lockId) {
        ItemStack stack = new ItemStack(Material.AMETHYST_SHARD);
        stack.editPersistentDataContainer(container -> {
            container.set(Keys.ARCHIVE_KEY, PersistentDataType.BYTE, (byte) 1);
            container.set(Keys.LOCK_ID, PersistentDataType.STRING, lockId.toString());
        });
        return stack;
    }

    /**
     * Lock template. The only extra data is the lock id: no name and no lore.
     */
    public static ItemStack lockTemplate(UUID lockId) {
        ItemStack stack = new ItemStack(Material.AMETHYST_SHARD);
        stack.editPersistentDataContainer(container ->
                container.set(Keys.LOCK_ID, PersistentDataType.STRING, lockId.toString()));
        return stack;
    }

    /**
     * Resonant Shard: crafting material dropped by the Purpur Watcher and
     * Shardlings and mined from amethyst clusters in the amethyst forest.
     * Paper base (no vanilla recipe uses it by accident; {@link ShardGuard}
     * cancels the ones that would), amethyst look, glint.
     *
     * <p>A new shard carries the English text. Holders see it in their own
     * language; whenever a shard leaves a player it goes back to exactly this
     * English form, so shards on the ground and in chests always stack.
     */
    public static ItemStack resonantShard(int amount) {
        ItemStack stack = new ItemStack(Material.PAPER, Math.max(1, amount));
        stack.setData(DataComponentTypes.ITEM_MODEL, Key.key("minecraft", "amethyst_shard"));
        stack.setData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true);
        stack.setData(DataComponentTypes.RARITY, ItemRarity.UNCOMMON);
        stack.editPersistentDataContainer(container ->
                container.set(Keys.RESONANT_SHARD, PersistentDataType.BYTE, (byte) 1));
        shardText(stack, Locale.US);
        return stack;
    }

    /** A single shard as a player with this locale sees it. */
    public static ItemStack resonantShard(Locale locale) {
        ItemStack stack = resonantShard(1);
        shardText(stack, locale);
        return stack;
    }

    public static boolean isResonantShard(ItemStack stack) {
        return marked(stack, Keys.RESONANT_SHARD);
    }

    public static boolean isBlade(ItemStack stack) {
        return marked(stack, Keys.WATCHERS_BLADE);
    }

    public static boolean isKey(ItemStack stack) {
        return marked(stack, Keys.ARCHIVE_KEY);
    }

    /** Blade or key: items whose text is rendered for the holder and stripped elsewhere. */
    public static boolean isMarked(ItemStack stack) {
        return isBlade(stack) || isKey(stack);
    }

    /** Any item whose text {@link #render} changes per holder. */
    public static boolean isRendered(ItemStack stack) {
        return isMarked(stack) || isResonantShard(stack);
    }

    public static boolean isKeyFor(ItemStack stack, UUID lockId) {
        return lockId != null && isKey(stack) && lockId.equals(lockId(stack));
    }

    public static UUID lockId(ItemStack stack) {
        if (stack == null || stack.getType().isAir()) {
            return null;
        }
        String raw = stack.getPersistentDataContainer().get(Keys.LOCK_ID, PersistentDataType.STRING);
        if (raw == null) {
            return null;
        }
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    /**
     * Renders the text for a holder's locale. Returns true when the stack
     * changed (the caller then writes it back to its slot). Also upgrades old
     * blades to the blocking blade.
     */
    public static boolean render(ItemStack stack, Locale locale, Translations translations) {
        Locale resolved = locale == null ? Locale.US : locale;
        if (isResonantShard(stack)) {
            return shardText(stack, resolved);
        }
        if (!isMarked(stack)) {
            return false;
        }
        boolean changed = upgradeBlade(stack);
        String code = resolved + RENDER_VERSION;
        String stored = stack.getPersistentDataContainer().get(Keys.NAME_LOCALE, PersistentDataType.STRING);
        if (code.equals(stored)) {
            return changed;
        }
        boolean blade = isBlade(stack);
        String nameKey = blade ? BLADE_TEXT : KEY_TEXT;
        Component name = translations.render(nameKey, resolved);
        List<Component> lore = blade
                ? List.of(translations.render(nameKey + ".lore", resolved), translations.render(nameKey + ".hint", resolved))
                : List.of(translations.render(nameKey + ".lore", resolved));
        stack.editMeta(meta -> {
            meta.itemName(name);
            meta.lore(lore);
            meta.getPersistentDataContainer().set(Keys.NAME_LOCALE, PersistentDataType.STRING, code);
        });
        return true;
    }

    /**
     * The text an item has away from any player: blade and key lose their
     * name; a shard returns to its English form. Returns true when it changed.
     */
    public static boolean clearDisplay(ItemStack stack) {
        if (isResonantShard(stack)) {
            return shardText(stack, Locale.US);
        }
        if (!isMarked(stack)) {
            return false;
        }
        if (!stack.hasData(DataComponentTypes.ITEM_NAME) && !stack.hasData(DataComponentTypes.LORE)
                && !stack.getPersistentDataContainer().has(Keys.NAME_LOCALE, PersistentDataType.STRING)) {
            return false;
        }
        stack.unsetData(DataComponentTypes.ITEM_NAME);
        stack.unsetData(DataComponentTypes.LORE);
        stack.editPersistentDataContainer(container -> container.remove(Keys.NAME_LOCALE));
        return true;
    }

    /**
     * Writes the shard's name and lore for a locale. Built only from the plain
     * string tables, so two shards rendered for the same language are always
     * identical stacks (they stack and match the recipe choices).
     */
    static boolean shardText(ItemStack stack, Locale locale) {
        Component name = Component.text(Translations.plain(SHARD_TEXT, locale));
        Component line = Component.text(Translations.plain(SHARD_TEXT + ".lore", locale))
                .decoration(TextDecoration.ITALIC, TextDecoration.State.FALSE);
        ItemLore lore = ItemLore.lore(List.of(line));
        Component currentName = stack.getData(DataComponentTypes.ITEM_NAME);
        ItemLore currentLore = stack.getData(DataComponentTypes.LORE);
        if (name.equals(currentName) && currentLore != null && currentLore.lines().equals(lore.lines())) {
            return false;
        }
        stack.setData(DataComponentTypes.ITEM_NAME, name);
        stack.setData(DataComponentTypes.LORE, lore);
        return true;
    }

    private static boolean marked(ItemStack stack, NamespacedKey key) {
        return stack != null
                && !stack.getType().isAir()
                && stack.getPersistentDataContainer().has(key, PersistentDataType.BYTE);
    }
}
