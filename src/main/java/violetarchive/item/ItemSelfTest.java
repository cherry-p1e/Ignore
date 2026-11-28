package violetarchive.item;

import io.papermc.paper.datacomponent.DataComponentTypes;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Keyed;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Container;
import org.bukkit.block.ShulkerBox;
import org.bukkit.block.TileState;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Directional;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.Pig;
import org.bukkit.entity.Shulker;
import org.bukkit.entity.ShulkerBullet;
import org.bukkit.entity.Zombie;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Recipe;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.loot.LootTables;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;
import violetarchive.Keys;
import violetarchive.core.Transients;
import violetarchive.enchant.AnimaService;
import violetarchive.enchant.ArchiveEnchants;
import violetarchive.enchant.RationBox;
import violetarchive.enchant.RationChoice;
import violetarchive.enchant.RationMeal;
import violetarchive.enchant.VindictaListener;

/**
 * {@code /violetarchive items selftest}: checks the item module on a live
 * server without any player. World checks run far out in the End
 * (x/z around 8000) on a small temporary platform, which is removed again,
 * together with every entity the test spawned. Prints one PASS/FAIL line
 * per check and a summary.
 */
final class ItemSelfTest {
    private static final PlainTextComponentSerializer PLAIN = PlainTextComponentSerializer.plainText();
    private static final int X = 8000;
    private static final int Y = 120;
    private static final int Z = 8000;

    private final ItemModule module;
    private final List<String> out = new ArrayList<>();
    private final List<Entity> spawned = new ArrayList<>();
    private final List<Block> placed = new ArrayList<>();
    private int pass;
    private int fail;

    ItemSelfTest(ItemModule module) {
        this.module = module;
    }

    List<String> run() {
        items();
        shards();
        recipes();
        rationLogic();
        rationBox();
        World world = testWorld();
        out.add("world " + world.getName() + " at " + X + " " + Y + " " + Z);
        try {
            platform(world);
            rationEffects(world);
            parry(world);
            vindicta(world);
            anima(world);
            floating(world);
        } finally {
            cleanup();
        }
        out.add("summary " + pass + " passed, " + fail + " failed");
        return out;
    }

    private void check(String name, boolean ok, String detail) {
        if (ok) {
            pass++;
        } else {
            fail++;
        }
        out.add((ok ? "PASS " : "FAIL ") + name + (detail == null || detail.isEmpty() ? "" : " (" + detail + ")"));
    }

    // --- factories and text -------------------------------------------------

    private void items() {
        ItemStack blade = ArchiveItems.blade();
        check("blade is marked diamond sword with blocks_attacks",
                ArchiveItems.isBlade(blade) && blade.getType() == Material.DIAMOND_SWORD
                        && blade.hasData(DataComponentTypes.BLOCKS_ATTACKS),
                "delay " + (blade.hasData(DataComponentTypes.BLOCKS_ATTACKS)
                        ? blade.getData(DataComponentTypes.BLOCKS_ATTACKS).blockDelaySeconds() : -1));
        ItemStack old = new ItemStack(Material.DIAMOND_SWORD);
        old.editPersistentDataContainer(c -> c.set(Keys.WATCHERS_BLADE, PersistentDataType.BYTE, (byte) 1));
        boolean upgraded = ArchiveItems.upgradeBlade(old);
        check("old blade upgraded lazily", upgraded && old.hasData(DataComponentTypes.BLOCKS_ATTACKS)
                && !ArchiveItems.upgradeBlade(old), null);
        ArchiveItems.render(blade, Locale.forLanguageTag("ru-RU"), module.plugin().translations());
        check("blade renders Russian name and two lore lines",
                "Клинок Смотрителя".equals(plain(blade.getData(DataComponentTypes.ITEM_NAME)))
                        && blade.getData(DataComponentTypes.LORE) != null
                        && blade.getData(DataComponentTypes.LORE).lines().size() == 2,
                plain(blade.getData(DataComponentTypes.ITEM_NAME)));
        UUID lock = UUID.randomUUID();
        ItemStack template = ArchiveItems.lockTemplate(lock);
        ItemStack key = ArchiveItems.key(lock);
        check("lock template and key unchanged",
                !template.isDataOverridden(DataComponentTypes.ITEM_NAME) && ArchiveItems.isKeyFor(key, lock)
                        && !ArchiveItems.isKey(template), null);
    }

    private void shards() {
        ItemStack neutral = ArchiveItems.resonantShard(3);
        check("shard factory: paper, marked, English text",
                neutral.getType() == Material.PAPER && neutral.getAmount() == 3 && ArchiveItems.isResonantShard(neutral)
                        && "Resonant Shard".equals(plain(neutral.getData(DataComponentTypes.ITEM_NAME))),
                plain(neutral.getData(DataComponentTypes.ITEM_NAME)));
        ItemStack ru = ArchiveItems.resonantShard(1);
        ArchiveItems.render(ru, Locale.forLanguageTag("ru-RU"), module.plugin().translations());
        ItemStack ru2 = ArchiveItems.resonantShard(Locale.forLanguageTag("ru"));
        check("shard renders Russian and stays a shard",
                "Резонирующий осколок".equals(plain(ru.getData(DataComponentTypes.ITEM_NAME))) && ArchiveItems.isResonantShard(ru),
                plain(ru.getData(DataComponentTypes.ITEM_NAME)));
        check("two Russian shards stack", ru.isSimilar(ru2), null);
        ItemStack de = ArchiveItems.resonantShard(1);
        boolean changed = ArchiveItems.render(de, Locale.GERMANY, module.plugin().translations());
        check("unsupported locale keeps the neutral shard", !changed && de.isSimilar(neutral), null);
        ItemStack back = ru.clone();
        ArchiveItems.clearDisplay(back);
        check("shard leaving a player stacks with neutral shards", back.isSimilar(neutral), null);
        check("render is idempotent", !ArchiveItems.render(ru2, Locale.forLanguageTag("ru-RU"), module.plugin().translations()), null);
        Inventory inventory = Bukkit.createInventory(null, 36);
        ItemStack a = ru.clone();
        a.setAmount(60);
        ItemStack b = ru2.clone();
        b.setAmount(10);
        inventory.setItem(0, a);
        inventory.setItem(5, b);
        MarkedItems.mergeShards(inventory);
        check("split shard stacks merge", inventory.getItem(0).getAmount() == 64 && inventory.getItem(5) != null
                && inventory.getItem(5).getAmount() == 6, null);
    }

    // --- recipes and the shard guard ---------------------------------------

    private void recipes() {
        World world = Bukkit.getWorlds().get(0);
        check("recipes registered", Bukkit.getRecipe(ArchiveRecipes.RATION_BOOK) != null
                && Bukkit.getRecipe(ArchiveRecipes.ANIMA_BOOK) != null, null);
        ItemStack neutral = ArchiveItems.resonantShard(1);
        ItemStack ru = ArchiveItems.resonantShard(Locale.forLanguageTag("ru-RU"));
        recipe(world, "ration from neutral shards", neutral, neutral, Material.GOLDEN_CARROT, ArchiveRecipes.RATION_BOOK);
        recipe(world, "ration from Russian shards", ru, ru, Material.GOLDEN_CARROT, ArchiveRecipes.RATION_BOOK);
        recipe(world, "ration from mixed shards", neutral, ru, Material.GOLDEN_CARROT, ArchiveRecipes.RATION_BOOK);
        recipe(world, "anima from shards", ru, neutral, Material.ENDER_PEARL, ArchiveRecipes.ANIMA_BOOK);
        ItemStack paper = new ItemStack(Material.PAPER);
        Recipe plain = Bukkit.getCraftingRecipe(matrix(paper, paper, Material.GOLDEN_CARROT), world);
        check("plain paper does not make a Ration book", !ArchiveRecipes.isArchive(plain), key(plain));
        ItemStack fake = new ItemStack(Material.PAPER);
        fake.setData(DataComponentTypes.ITEM_NAME, Component.text("Resonant Shard"));
        Recipe renamed = Bukkit.getCraftingRecipe(matrix(fake, fake, Material.GOLDEN_CARROT), world);
        check("named paper without the mark does not match", !ArchiveRecipes.isArchive(renamed), key(renamed));
        ItemStack[] grid = matrix(neutral, ru, Material.GOLDEN_CARROT);
        ItemStack result = Bukkit.craftItemResult(grid, world).getResult();
        Enchantment ration = ArchiveEnchants.ration();
        check("crafted Ration book stores Ration", result != null && result.getItemMeta() instanceof EnchantmentStorageMeta meta
                && ration != null && meta.hasStoredEnchant(ration), ItemDebug.describe(result));
        ItemStack[] book = new ItemStack[9];
        book[0] = neutral.clone();
        book[1] = neutral.clone();
        book[2] = neutral.clone();
        book[3] = new ItemStack(Material.LEATHER);
        Recipe vanilla = Bukkit.getCraftingRecipe(book, world);
        check("vanilla book recipe with shards is cancelled", vanilla != null && ShardGuard.blocks(book, vanilla), key(vanilla));
        check("archive recipe with shards is allowed",
                !ShardGuard.blocks(grid, Bukkit.getRecipe(ArchiveRecipes.RATION_BOOK)), null);
    }

    private void recipe(World world, String name, ItemStack first, ItemStack second, Material catalyst, org.bukkit.NamespacedKey expected) {
        Recipe found = Bukkit.getCraftingRecipe(matrix(first, second, catalyst), world);
        check(name, found instanceof Keyed keyed && expected.equals(keyed.getKey()), key(found));
    }

    private static ItemStack[] matrix(ItemStack first, ItemStack second, Material catalyst) {
        ItemStack[] grid = new ItemStack[9];
        grid[0] = new ItemStack(Material.BOOK);
        grid[1] = first.asOne();
        grid[3] = second.asOne();
        grid[4] = new ItemStack(catalyst);
        return grid;
    }

    private static String key(Recipe recipe) {
        return recipe instanceof Keyed keyed ? keyed.getKey().toString() : "none";
    }

    // --- Ration ------------------------------------------------------------

    private void rationLogic() {
        Material[] harmful = {Material.ROTTEN_FLESH, Material.SPIDER_EYE, Material.POISONOUS_POTATO, Material.PUFFERFISH,
                Material.SUSPICIOUS_STEW, Material.CHORUS_FRUIT, Material.CHICKEN};
        List<String> wrong = new ArrayList<>();
        for (Material material : harmful) {
            RationChoice.Food food = RationMeal.food(new ItemStack(material));
            if (food == null || !food.harmful()) {
                wrong.add(material.name());
            }
        }
        for (Material material : new Material[] {Material.BREAD, Material.COOKED_BEEF, Material.GOLDEN_CARROT,
                Material.HONEY_BOTTLE, Material.MUSHROOM_STEW}) {
            RationChoice.Food food = RationMeal.food(new ItemStack(material));
            if (food == null || food.harmful() || food.remedy()) {
                wrong.add(material.name());
            }
        }
        check("harmful foods recognised from consume effects", wrong.isEmpty(), String.join(",", wrong));
        RationChoice.Food golden = RationMeal.food(new ItemStack(Material.GOLDEN_APPLE));
        RationChoice.Food enchanted = RationMeal.food(new ItemStack(Material.ENCHANTED_GOLDEN_APPLE));
        check("golden apples are remedies, the plain one weaker",
                golden != null && enchanted != null && golden.remedy() && enchanted.remedy()
                        && golden.potency() < enchanted.potency(),
                golden == null || enchanted == null ? "null" : golden.potency() + " < " + enchanted.potency());
        List<RationChoice.Food> foods = List.of(
                RationMeal.food(new ItemStack(Material.BREAD)),
                RationMeal.food(new ItemStack(Material.COOKED_BEEF)),
                RationMeal.food(new ItemStack(Material.ROTTEN_FLESH)),
                golden);
        check("eats bread at 14/20, nothing at 19/20, beef at 5/20, apple at low health",
                RationChoice.choose(14, false, 6, foods) == 0 && RationChoice.choose(19, false, 6, foods) == -1
                        && RationChoice.choose(5, false, 6, foods) == 1 && RationChoice.choose(20, true, 6, foods) == 3,
                RationChoice.choose(14, false, 6, foods) + "," + RationChoice.choose(19, false, 6, foods) + ","
                        + RationChoice.choose(5, false, 6, foods) + "," + RationChoice.choose(20, true, 6, foods));
    }

    private void rationBox() {
        ItemStack box = ItemDebug.rationBox();
        RationBox read = RationBox.read(box);
        check("ration box readable", read != null && read.inventory().getItem(0) != null, ItemDebug.contents(box));
        if (read == null) {
            return;
        }
        List<ItemStack> overflow = read.takeOne(6);
        ItemStack bowl = read.inventory().getItem(6);
        read.write();
        RationBox again = RationBox.read(box);
        check("stew leaves its bowl in the box", overflow.isEmpty() && bowl != null && bowl.getType() == Material.BOWL
                && again.inventory().getItem(6) != null && again.inventory().getItem(6).getType() == Material.BOWL,
                ItemDebug.contents(box));
        ItemStack full = new ItemStack(Material.SHULKER_BOX);
        RationBox crowded = RationBox.read(full);
        for (int slot = 0; slot < crowded.inventory().getSize(); slot++) {
            crowded.inventory().setItem(slot, new ItemStack(Material.HONEY_BOTTLE, 16));
        }
        List<ItemStack> spill = crowded.takeOne(0);
        check("remainder that does not fit is handed back for dropping",
                spill.size() == 1 && spill.get(0).getType() == Material.GLASS_BOTTLE
                        && crowded.inventory().getItem(0).getAmount() == 15,
                spill.toString());
    }

    private void rationEffects(World world) {
        // Not a zombie: undead mobs ignore regeneration and poison.
        Pig eater = world.spawn(new Location(world, X + 0.5, Y + 1, Z + 3.5), Pig.class, p -> {
            p.setAI(false);
            p.setSilent(true);
            p.setPersistent(false);
            Transients.tag(p);
        });
        spawned.add(eater);
        RationMeal.apply(eater, new ItemStack(Material.GOLDEN_APPLE));
        check("golden apple applies regeneration and absorption",
                eater.hasPotionEffect(PotionEffectType.REGENERATION) && eater.hasPotionEffect(PotionEffectType.ABSORPTION), null);
        eater.addPotionEffect(new PotionEffect(PotionEffectType.POISON, 200, 0));
        RationMeal.apply(eater, new ItemStack(Material.HONEY_BOTTLE));
        check("honey bottle removes poison", !eater.hasPotionEffect(PotionEffectType.POISON), null);
        RationMeal.apply(eater, new ItemStack(Material.MILK_BUCKET));
        check("milk clears effects", eater.getActivePotionEffects().isEmpty(), null);
        ItemStack stew = new ItemStack(Material.MUSHROOM_STEW);
        ItemStack rest = RationMeal.remainder(stew);
        check("stew remainder is a bowl", rest != null && rest.getType() == Material.BOWL, null);
    }

    // --- blade -------------------------------------------------------------

    private void parry(World world) {
        boolean decisions = ParryWindow.decide(true, 0, 6, false, true) == ParryWindow.Outcome.PARRY
                && ParryWindow.decide(true, 6, 6, false, true) == ParryWindow.Outcome.PARRY
                && ParryWindow.decide(true, 7, 6, false, true) == ParryWindow.Outcome.BLOCK
                && ParryWindow.decide(true, 2, 6, true, true) == ParryWindow.Outcome.BLOCK
                && ParryWindow.decide(true, 2, 6, false, false) == ParryWindow.Outcome.NONE
                && ParryWindow.decide(false, 2, 6, false, true) == ParryWindow.Outcome.NONE;
        check("parry window decisions", decisions, null);
        Location shulkerAt = new Location(world, X + 4.5, Y, Z + 4.5);
        Shulker shulker = world.spawn(shulkerAt, Shulker.class, s -> {
            s.setAI(false);
            s.setPersistent(false);
        });
        spawned.add(shulker);
        Zombie reflector = spawnZombie(world, new Location(world, X + 0.5, Y, Z + 4.5));
        ShulkerBullet bullet = BladeParry.reflect(reflector.getEyeLocation(), reflector, shulker);
        spawned.add(bullet);
        check("reflected bullet flies at its shooter for the parrying side",
                bullet.isValid() && bullet.getTarget() == shulker && bullet.getShooter() == reflector
                        && bullet.getPersistentDataContainer().has(BladeParry.REFLECTED, PersistentDataType.BYTE), null);
        Vector before = reflector.getVelocity();
        BladeParry.push(reflector, new Location(world, X - 1.5, Y, Z + 4.5), 0.6);
        check("parried mob is pushed away", reflector.getVelocity().getX() > before.getX() + 0.3,
                String.format(Locale.ROOT, "vx %.2f", reflector.getVelocity().getX()));
    }

    private void vindicta(World world) {
        Zombie shooter = spawnZombie(world, new Location(world, X + 6.5, Y, Z + 2.5));
        Arrow arrow = world.spawn(new Location(world, X + 6.5, Y + 2, Z + 2.5), Arrow.class, a -> a.setShooter(shooter));
        spawned.add(arrow);
        check("Vindicta sees the shooter behind a projectile",
                VindictaListener.attacker(arrow) == shooter && VindictaListener.attacker(shooter) == shooter, null);
        check("Vindicta cooldown starts ready", module.vindicta().ready(UUID.randomUUID(), Bukkit.getCurrentTick()), null);
    }

    // --- Anima -------------------------------------------------------------

    private void anima(World world) {
        Block box = world.getBlockAt(X, Y, Z);
        box.setType(Material.PURPLE_SHULKER_BOX, false);
        placed.add(box);
        UUID owner = UUID.randomUUID();
        if (box.getState(false) instanceof Container container) {
            container.getInventory().setItem(0, new ItemStack(Material.DIAMOND, 5));
            container.getInventory().setItem(13, ArchiveItems.resonantShard(2));
        }
        if (box.getState() instanceof ShulkerBox state) {
            state.customName(Component.text("Satchel"));
            state.setLockItem(new ItemStack(Material.DIAMOND));
            state.setLootTable(LootTables.SIMPLE_DUNGEON.getLootTable(), 42L);
            state.getPersistentDataContainer().set(Keys.ANIMA_OWNER, PersistentDataType.STRING, owner.toString());
            state.update(true, false);
        }
        module.anima().track(box);
        BlockFace facing = box.getBlockData() instanceof Directional d ? d.getFacing() : null;
        Block moved = module.anima().follow(box, 3.0, 0.2);
        check("box steps one block toward its owner", moved != null && moved.getX() == X + 1 && moved.getY() == Y
                && box.getType() == Material.AIR, moved == null ? "stayed" : moved.getX() + " " + moved.getY() + " " + moved.getZ());
        if (moved == null) {
            return;
        }
        placed.add(moved);
        check("contents, name, lock, loot table and owner move with it", keeps(moved, owner), describeBox(moved));
        BlockFace now = moved.getBlockData() instanceof Directional d ? d.getFacing() : null;
        check("lid rolls a quarter turn", facing == BlockFace.UP && now == BlockFace.EAST, facing + "->" + now);

        Block above = moved.getRelative(BlockFace.UP);
        above.setType(Material.TORCH, false);
        placed.add(above);
        Block stranded = module.anima().follow(moved, 3.0, 0.0);
        check("refuses to strand a torch on top", stranded == null && Tag.SHULKER_BOXES.isTagged(moved.getType()), null);
        above.setType(Material.AIR, false);

        Block wall = moved.getRelative(BlockFace.EAST);
        wall.setType(Material.END_STONE, false);
        placed.add(wall);
        Block climbed = module.anima().follow(moved, 3.0, 0.0);
        check("climbs one block onto a step", climbed != null && climbed.getY() == Y + 1 && climbed.getX() == X + 2,
                climbed == null ? "stayed" : climbed.getX() + " " + climbed.getY() + " " + climbed.getZ());
        if (climbed == null) {
            return;
        }
        placed.add(climbed);
        Block blocked = module.anima().follow(climbed, 0.0, 3.0);
        check("does not walk off into the void", blocked == null, null);

        Block piston = climbed.getRelative(BlockFace.WEST);
        BlockData pistonData = Material.PISTON.createBlockData(data -> ((Directional) data).setFacing(BlockFace.EAST));
        piston.setBlockData(pistonData, false);
        placed.add(piston);
        BlockPistonExtendEvent push = new BlockPistonExtendEvent(piston, List.of(), BlockFace.EAST);
        Bukkit.getPluginManager().callEvent(push);
        check("piston push into an Anima box is cancelled", push.isCancelled(), null);
        piston.setType(Material.AIR, false);

        Location center = climbed.getLocation().add(0.5, 0.5, 0.5);
        world.createExplosion(center, 2.0f, false, true);
        Item drop = null;
        for (Entity entity : world.getNearbyEntities(center, 4, 4, 4)) {
            if (entity instanceof Item item && Tag.SHULKER_BOXES.isTagged(item.getItemStack().getType())) {
                drop = item;
            } else if (entity instanceof Item item) {
                spawned.add(item);
            }
        }
        if (drop != null) {
            spawned.add(drop);
        }
        ItemStack dropped = drop == null ? null : drop.getItemStack();
        check("explosion drops the box whole with Anima",
                dropped != null && ArchiveEnchants.has(dropped, ArchiveEnchants.ANIMA) && ItemDebug.contents(dropped).contains("diamondx5")
                        && dropped.getData(DataComponentTypes.CUSTOM_NAME) != null && climbed.getType() == Material.AIR,
                dropped == null ? "no drop, block " + climbed.getType() : ItemDebug.describe(dropped));
    }

    private static boolean keeps(Block block, UUID owner) {
        if (!(block.getState() instanceof ShulkerBox state)) {
            return false;
        }
        // Read the loot table before touching the inventory: reading contents may roll the table.
        boolean loot = state.getLootTable() != null;
        ItemStack first = state.getInventory().getItem(0);
        ItemStack shard = state.getInventory().getItem(13);
        return first != null && first.getType() == Material.DIAMOND && first.getAmount() == 5
                && ArchiveItems.isResonantShard(shard)
                && "Satchel".equals(plain(state.customName()))
                && state.isLocked()
                && loot
                && owner.equals(AnimaService.owner(block));
    }

    private static String describeBox(Block block) {
        if (!(block.getState() instanceof ShulkerBox state)) {
            return block.getType().name();
        }
        String loot = String.valueOf(state.getLootTable());
        return "name " + plain(state.customName()) + " locked " + state.isLocked() + " loot " + loot
                + " owner " + AnimaService.owner(block) + " slot0 " + state.getInventory().getItem(0);
    }

    // --- floating books ----------------------------------------------------

    private void floating(World world) {
        Enchantment ration = ArchiveEnchants.ration();
        if (ration == null) {
            check("floating books", false, "ration not registered");
            return;
        }
        int before = module.floating().count();
        Item grounded = world.dropItem(new Location(world, X + 0.5, Y + 1.5, Z - 2.5), ArchiveEnchants.storedBook(ration));
        spawned.add(grounded);
        check("archive book above ground floats", module.floating().count() == before + 1 && module.floating().running(), null);
        Item overVoid = world.dropItem(new Location(world, X + 40.5, Y + 80, Z + 40.5), ArchiveEnchants.storedBook(ration));
        spawned.add(overVoid);
        check("archive book over the void does not float", module.floating().count() == before + 1, null);
        Item plain = world.dropItem(new Location(world, X + 0.5, Y + 1.5, Z - 1.5), new ItemStack(Material.ENCHANTED_BOOK));
        spawned.add(plain);
        check("ordinary book does not float", module.floating().count() == before + 1, null);
        grounded.remove();
        overVoid.remove();
        plain.remove();
        module.floating().tick();
        check("float ticker forgets removed books and stops", module.floating().count() == before
                && (before > 0 || !module.floating().running()), "count " + module.floating().count());
    }

    // --- helpers -----------------------------------------------------------

    private static World testWorld() {
        for (World world : Bukkit.getWorlds()) {
            if (world.getEnvironment() == World.Environment.THE_END) {
                return world;
            }
        }
        return Bukkit.getWorlds().get(0);
    }

    private void platform(World world) {
        world.getChunkAt(X >> 4, Z >> 4).load(true);
        for (int x = X - 3; x <= X + 8; x++) {
            for (int z = Z - 3; z <= Z + 6; z++) {
                world.getChunkAt(x >> 4, z >> 4).load(true);
                for (int y = Y; y <= Y + 3; y++) {
                    Block air = world.getBlockAt(x, y, z);
                    if (!air.getType().isAir()) {
                        air.setType(Material.AIR, false);
                    }
                }
            }
        }
        for (int x = X - 3; x <= X + 8; x++) {
            for (int z = Z - 3; z <= Z + 6; z++) {
                if (x == X + 2 && z == Z) {
                    continue; // a hole the box must not step into without ground
                }
                Block floor = world.getBlockAt(x, Y - 1, z);
                floor.setType(Material.END_STONE, false);
                placed.add(floor);
            }
        }
        // The box climbs onto the step at X+2 and must then refuse the open edge to the south.
        for (int x = X + 1; x <= X + 3; x++) {
            for (int z = Z + 1; z <= Z + 1; z++) {
                world.getBlockAt(x, Y - 1, z).setType(Material.AIR, false);
                world.getBlockAt(x, Y, z).setType(Material.AIR, false);
            }
        }
    }

    private Zombie spawnZombie(World world, Location at) {
        Zombie zombie = world.spawn(at, Zombie.class, z -> {
            z.setAI(false);
            z.setSilent(true);
            z.setPersistent(false);
            Transients.tag(z);
        });
        spawned.add(zombie);
        return zombie;
    }

    private void cleanup() {
        for (Entity entity : spawned) {
            if (entity.isValid()) {
                entity.remove();
            }
        }
        for (int i = placed.size() - 1; i >= 0; i--) {
            Block block = placed.get(i);
            if (block.getState(false) instanceof Container container) {
                container.getInventory().clear();
            }
            if (block.getState(false) instanceof TileState) {
                module.anima().forget(block);
            }
            block.setType(Material.AIR, false);
        }
        module.floating().tick();
    }

    private static String plain(Component component) {
        return component == null ? "none" : PLAIN.serialize(component);
    }
}
