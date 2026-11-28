package violetarchive.item;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import io.papermc.paper.block.TileStateInventoryHolder;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.BlocksAttacks;
import io.papermc.paper.datacomponent.item.PotionContents;
import io.papermc.paper.persistence.PersistentDataContainerView;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Chunk;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Tag;
import org.bukkit.block.BlockState;
import org.bukkit.command.CommandSender;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.ShulkerBullet;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionType;
import violetarchive.debug.DebugRoot;
import violetarchive.enchant.AnimaService;
import violetarchive.enchant.ArchiveEnchants;

/**
 * {@code /violetarchive items ...}: admin tools for the item module. Every
 * subcommand except {@code selftest} needs a player; {@code selftest} also
 * runs from the console.
 */
final class ItemDebug {
    private static final PlainTextComponentSerializer PLAIN = PlainTextComponentSerializer.plainText();

    private ItemDebug() {
    }

    static void build(LiteralArgumentBuilder<CommandSourceStack> node, ItemModule module) {
        node.executes(ctx -> reply(ctx, "give, trigger, inspect, selftest"))
                .then(Commands.literal("give")
                        .then(give("blade", module, (m, p) -> render(m, p, ArchiveItems.blade())))
                        .then(Commands.literal("shard")
                                .executes(ctx -> player(ctx, module, p -> giveShards(module, p, 2)))
                                .then(Commands.argument("n", IntegerArgumentType.integer(1, 64))
                                        .executes(ctx -> player(ctx, module,
                                                p -> giveShards(module, p, IntegerArgumentType.getInteger(ctx, "n"))))))
                        .then(give("ration", module, (m, p) -> ArchiveEnchants.storedBook(need(ArchiveEnchants.ration()))))
                        .then(give("anima", module, (m, p) -> ArchiveEnchants.storedBook(need(ArchiveEnchants.anima()))))
                        .then(give("vindicta", module, (m, p) -> ArchiveEnchants.storedBook(need(ArchiveEnchants.vindicta()))))
                        .then(give("chestplate", module, (m, p) -> enchanted(Material.DIAMOND_CHESTPLATE, ArchiveEnchants.vindicta())))
                        .then(give("elytra", module, (m, p) -> enchanted(Material.ELYTRA, ArchiveEnchants.vindicta())))
                        .then(give("ration-box", module, (m, p) -> rationBox()))
                        .then(give("anima-box", module, (m, p) -> enchanted(Material.PURPLE_SHULKER_BOX, ArchiveEnchants.anima()))))
                .then(Commands.literal("trigger")
                        .then(Commands.literal("ration").executes(ctx -> player(ctx, module, p -> triggerRation(module, p))))
                        .then(Commands.literal("anima").executes(ctx -> player(ctx, module, p -> triggerAnima(module, p))))
                        .then(Commands.literal("vindicta").executes(ctx -> player(ctx, module, p -> triggerVindicta(module, p)))))
                .then(Commands.literal("inspect").executes(ctx -> player(ctx, module, p -> inspect(module, p))))
                .then(Commands.literal("selftest").executes(ctx -> {
                    CommandSender sender = ctx.getSource().getSender();
                    if (!enabled(module, sender)) {
                        return 0;
                    }
                    try {
                        for (String line : new ItemSelfTest(module).run()) {
                            DebugRoot.say(sender, line);
                        }
                    } catch (RuntimeException exception) {
                        DebugRoot.say(sender, "FAIL selftest crashed: " + exception);
                        module.plugin().getLogger().log(Level.WARNING, "items selftest crashed", exception);
                    }
                    return 1;
                }));
    }

    private interface Gift {
        ItemStack make(ItemModule module, Player player);
    }

    private static LiteralArgumentBuilder<CommandSourceStack> give(String name, ItemModule module, Gift gift) {
        return Commands.literal(name).executes(ctx -> player(ctx, module, p -> {
            ItemStack stack = gift.make(module, p);
            String text = describe(stack);
            offer(p, stack);
            module.ration().notice(p);
            DebugRoot.say(p, "gave " + name + ": " + text);
        }));
    }

    private static int reply(CommandContext<CommandSourceStack> ctx, String text) {
        DebugRoot.say(ctx.getSource().getSender(), text);
        return 1;
    }

    private static boolean enabled(ItemModule module, CommandSender sender) {
        if (module.plugin() == null || !module.plugin().isEnabled()) {
            DebugRoot.say(sender, "plugin is not enabled");
            return false;
        }
        return true;
    }

    private static int player(CommandContext<CommandSourceStack> ctx, ItemModule module, Consumer<Player> action) {
        CommandSender sender = ctx.getSource().getSender();
        if (!(sender instanceof Player player)) {
            DebugRoot.say(sender, "a player has to run this");
            return 0;
        }
        if (!enabled(module, sender)) {
            return 0;
        }
        try {
            action.accept(player);
        } catch (RuntimeException exception) {
            DebugRoot.say(player, "error " + exception.getClass().getSimpleName() + ": " + exception.getMessage());
            module.plugin().getLogger().log(Level.WARNING, "items debug command failed", exception);
        }
        return 1;
    }

    private static Enchantment need(Enchantment enchantment) {
        if (enchantment == null) {
            throw new IllegalStateException("enchantment is not registered");
        }
        return enchantment;
    }

    private static ItemStack render(ItemModule module, Player player, ItemStack stack) {
        ArchiveItems.render(stack, player.locale(), module.plugin().translations());
        return stack;
    }

    private static void giveShards(ItemModule module, Player player, int amount) {
        offer(player, render(module, player, ArchiveItems.resonantShard(amount)));
        ArchiveRecipes.discover(player);
        DebugRoot.say(player, "gave " + amount + " shard(s); recipes discovered "
                + player.hasDiscoveredRecipe(ArchiveRecipes.RATION_BOOK) + "/" + player.hasDiscoveredRecipe(ArchiveRecipes.ANIMA_BOOK));
    }

    private static ItemStack enchanted(Material material, Enchantment enchantment) {
        ItemStack stack = new ItemStack(material);
        stack.addUnsafeEnchantment(need(enchantment), 1);
        return stack;
    }

    /** A Ration box with ordinary food, harmful food, a golden apple, potions and milk. */
    static ItemStack rationBox() {
        ItemStack box = enchanted(Material.SHULKER_BOX, ArchiveEnchants.ration());
        box.editMeta(BlockStateMeta.class, meta -> {
            BlockState state = meta.getBlockState();
            if (state instanceof TileStateInventoryHolder holder) {
                Inventory inventory = holder.getSnapshotInventory();
                inventory.setItem(0, new ItemStack(Material.BREAD, 4));
                inventory.setItem(1, new ItemStack(Material.COOKIE, 4));
                inventory.setItem(2, new ItemStack(Material.COOKED_BEEF, 4));
                inventory.setItem(3, new ItemStack(Material.ROTTEN_FLESH, 4));
                inventory.setItem(4, new ItemStack(Material.SPIDER_EYE, 2));
                inventory.setItem(5, new ItemStack(Material.GOLDEN_APPLE, 1));
                inventory.setItem(6, new ItemStack(Material.MUSHROOM_STEW, 1));
                inventory.setItem(7, potion(Material.POTION, PotionType.HEALING));
                inventory.setItem(8, potion(Material.SPLASH_POTION, PotionType.HEALING));
                inventory.setItem(9, new ItemStack(Material.MILK_BUCKET));
                meta.setBlockState(state);
            }
        });
        return box;
    }

    private static ItemStack potion(Material material, PotionType type) {
        ItemStack stack = new ItemStack(material);
        stack.setData(DataComponentTypes.POTION_CONTENTS, PotionContents.potionContents().potion(type));
        return stack;
    }

    private static void offer(Player player, ItemStack stack) {
        for (ItemStack extra : player.getInventory().addItem(stack).values()) {
            player.getWorld().dropItem(player.getLocation(), extra);
        }
    }

    private static void triggerRation(ItemModule module, Player player) {
        module.ration().notice(player);
        int food = player.getFoodLevel();
        double health = player.getHealth();
        String before = rationBoxes(player);
        String did = module.ration().feed(player);
        DebugRoot.say(player, "ration " + (did == null ? "nothing" : did)
                + " food " + food + "->" + player.getFoodLevel()
                + " health " + health + "->" + player.getHealth()
                + " before [" + before + "] after [" + rationBoxes(player) + "]");
    }

    private static void triggerAnima(ItemModule module, Player player) {
        List<String> before = animaSpots(player);
        module.anima().tick();
        DebugRoot.say(player, "anima follow " + ItemSettings.current().followDistance()
                + " tracked " + module.anima().size()
                + " before " + String.join(" | ", before)
                + " after " + String.join(" | ", animaSpots(player)));
    }

    private static void triggerVindicta(ItemModule module, Player player) {
        LivingEntity target = null;
        double best = Double.MAX_VALUE;
        for (Entity entity : player.getNearbyEntities(16, 8, 16)) {
            if (entity instanceof LivingEntity living && !(entity instanceof Player) && living.isValid()) {
                double distance = entity.getLocation().distanceSquared(player.getLocation());
                if (distance < best) {
                    best = distance;
                    target = living;
                }
            }
        }
        if (target == null) {
            DebugRoot.say(player, "vindicta: no mob within 16 blocks");
            return;
        }
        ShulkerBullet bullet = module.vindicta().launch(player, target);
        DebugRoot.say(player, bullet == null
                ? "vindicta did not fire (wear a Vindicta chestplate)"
                : "vindicta bullet at " + target.getType().name().toLowerCase(Locale.ROOT)
                        + " marked " + bullet.getPersistentDataContainer().has(violetarchive.Keys.VINDICTA_BULLET, PersistentDataType.BYTE));
    }

    private static void inspect(ItemModule module, Player player) {
        ItemSettings s = ItemSettings.current();
        DebugRoot.say(player, "locale " + player.locale()
                + " recipes " + player.hasDiscoveredRecipe(ArchiveRecipes.RATION_BOOK) + "/" + player.hasDiscoveredRecipe(ArchiveRecipes.ANIMA_BOOK)
                + " ration carriers " + module.ration().carrierCount()
                + " anima boxes " + module.anima().size()
                + " floating books " + module.floating().count());
        DebugRoot.say(player, "settings parry " + s.parryWindowTicks() + "t cooldown " + s.parryCooldownTicks()
                + "t follow " + s.followDistance() + " min " + s.minDistance()
                + " vindicta " + s.vindictaChance() + "/" + s.vindictaCooldownTicks() + "t");
        ItemStack hand = player.getInventory().getItemInMainHand();
        DebugRoot.say(player, "hand " + describe(hand));
        if (player.isHandRaised()) {
            DebugRoot.say(player, "raised " + describe(player.getActiveItem()) + " used " + player.getActiveItemUsedTime()
                    + "t blocking " + player.isBlocking() + " cooldown " + player.getCooldown(hand));
        }
        for (Enchantment enchantment : new Enchantment[] {ArchiveEnchants.vindicta(), ArchiveEnchants.ration(), ArchiveEnchants.anima()}) {
            if (enchantment == null) {
                DebugRoot.say(player, "enchant missing");
                continue;
            }
            DebugRoot.say(player, "enchant " + enchantment.getKey() + " on hand " + enchantment.canEnchantItem(hand)
                    + " level " + hand.getEnchantmentLevel(enchantment));
        }
    }

    static String describe(ItemStack stack) {
        if (stack == null || stack.getType().isAir()) {
            return "air";
        }
        ItemMeta meta = stack.getItemMeta();
        StringBuilder text = new StringBuilder(stack.getType().name().toLowerCase(Locale.ROOT)).append('x').append(stack.getAmount());
        Component name = stack.getData(DataComponentTypes.ITEM_NAME);
        if (name != null) {
            text.append(" name \"").append(PLAIN.serialize(name)).append('"');
        }
        if (meta != null && meta.hasLore() && meta.lore() != null) {
            List<String> lines = new ArrayList<>();
            for (Component line : meta.lore()) {
                lines.add(PLAIN.serialize(line));
            }
            text.append(" lore \"").append(String.join(" / ", lines)).append('"');
        }
        BlocksAttacks blocks = stack.getData(DataComponentTypes.BLOCKS_ATTACKS);
        if (blocks != null) {
            text.append(" blocks_attacks delay ").append(blocks.blockDelaySeconds()).append('s');
        }
        text.append(" pdc ").append(pdc(stack.getPersistentDataContainer()));
        if (!stack.getEnchantments().isEmpty()) {
            text.append(" enchants ").append(stack.getEnchantments().keySet().stream().map(e -> e.getKey().getKey()).toList());
        }
        if (Tag.SHULKER_BOXES.isTagged(stack.getType())) {
            text.append(" contents [").append(contents(stack)).append(']');
        }
        return text.toString();
    }

    private static String pdc(PersistentDataContainerView container) {
        if (container.getKeys().isEmpty()) {
            return "none";
        }
        List<String> parts = new ArrayList<>();
        for (NamespacedKey key : container.getKeys()) {
            String value = container.has(key, PersistentDataType.STRING) ? container.get(key, PersistentDataType.STRING)
                    : container.has(key, PersistentDataType.BYTE) ? String.valueOf(container.get(key, PersistentDataType.BYTE)) : "?";
            parts.add(key.getKey() + "=" + value);
        }
        return String.join(",", parts);
    }

    static String contents(ItemStack box) {
        if (!(box.getItemMeta() instanceof BlockStateMeta meta) || !(meta.getBlockState() instanceof TileStateInventoryHolder holder)) {
            return "";
        }
        List<String> parts = new ArrayList<>();
        for (ItemStack stack : holder.getSnapshotInventory().getContents()) {
            if (stack != null && !stack.getType().isAir()) {
                parts.add(stack.getType().name().toLowerCase(Locale.ROOT) + "x" + stack.getAmount());
            }
        }
        return String.join(" ", parts);
    }

    private static String rationBoxes(Player player) {
        List<String> parts = new ArrayList<>();
        for (ItemStack stack : player.getInventory().getContents()) {
            if (ArchiveEnchants.has(stack, ArchiveEnchants.RATION)) {
                parts.add(contents(stack));
            }
        }
        return String.join(" ; ", parts);
    }

    private static List<String> animaSpots(Player player) {
        List<String> spots = new ArrayList<>();
        Chunk center = player.getLocation().getChunk();
        for (int cx = -2; cx <= 2; cx++) {
            for (int cz = -2; cz <= 2; cz++) {
                if (!player.getWorld().isChunkLoaded(center.getX() + cx, center.getZ() + cz)) {
                    continue;
                }
                Chunk chunk = player.getWorld().getChunkAt(center.getX() + cx, center.getZ() + cz);
                for (BlockState state : chunk.getTileEntities(b -> Tag.SHULKER_BOXES.isTagged(b.getType()), false)) {
                    if (AnimaService.isAnima(state.getBlock())) {
                        spots.add(state.getX() + " " + state.getY() + " " + state.getZ());
                    }
                }
            }
        }
        return spots;
    }
}
