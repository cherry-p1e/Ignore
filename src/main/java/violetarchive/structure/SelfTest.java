package violetarchive.structure;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.DyeColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.Container;
import org.bukkit.block.TileState;
import org.bukkit.command.CommandSender;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.Ageable;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Evoker;
import org.bukkit.entity.Item;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Shulker;
import org.bukkit.entity.Zombie;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.generator.structure.Structure;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.loot.LootTable;
import org.bukkit.loot.Lootable;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.StructureSearchResult;
import violetarchive.debug.DebugRoot;
import violetarchive.item.ArchiveItems;

/**
 * Console self test ({@code /violetarchive structure selftest}). Builds a
 * small test site far out in the End (x = z = 5000), drives the real seal,
 * key, guard, repair and loot code against it, prints one PASS/FAIL line per
 * check and removes everything again. Checks that need game ticks (a real
 * hopper, a key respawn) report later through {@code selftest-report}.
 *
 * <p>{@code selftest gen} finds an ungenerated library and tower far away,
 * generates their chunks and checks that generation armed them, that the
 * Bound template mobs arrived with their {@code violetarchive:enemy} id, and
 * how much of the foundation stands on terrain.
 */
final class SelfTest {
    private static final int BASE_X = 5000;
    private static final int BASE_Z = 5000;
    private static final int BASE_Y = 120;

    private final StructureModule module;
    private final List<String> later = new ArrayList<>();
    private int waiting;
    private Runnable cleanup;
    private long startedAt;

    SelfTest(StructureModule module) {
        this.module = module;
    }

    static World end() {
        for (World world : Bukkit.getWorlds()) {
            if (world.getEnvironment() == World.Environment.THE_END) {
                return world;
            }
        }
        return null;
    }

    // --- immediate checks ------------------------------------------------------

    void run(CommandSender sender) {
        World end = end();
        if (end == null) {
            DebugRoot.say(sender, "FAIL no End world");
            return;
        }
        Out out = new Out(sender);
        int x = BASE_X;
        int y = BASE_Y;
        int z = BASE_Z;
        for (int cx = (x - 2) >> 4; cx <= (x + 10) >> 4; cx++) {
            for (int cz = (z - 2) >> 4; cz <= (z + 10) >> 4; cz++) {
                end.getChunkAt(cx, cz);
            }
        }
        clear(end, x, y, z);
        module.registry().eraseWithin(end, x - 2, y - 3, z - 2, x + 10, y + 4, z + 9);
        for (int dx = -1; dx <= 9; dx++) {
            for (int dz = -1; dz <= 8; dz++) {
                end.getBlockAt(x + dx, y - 2, z + dz).setType(Material.END_STONE, false);
            }
        }
        startedAt = end.getGameTime();
        SealListener seals = module.seals();
        SealRegistry registry = module.registry();

        // A: sealed chest standing on a hopper (break, hopper, key return).
        Block chestA = end.getBlockAt(x, y, z);
        Block hopper = end.getBlockAt(x, y - 1, z);
        hopper.setType(Material.HOPPER, false);
        chestA.setType(Material.CHEST, false);
        UUID lockA = UUID.randomUUID();
        boolean sealed = Seals.seal(chestA, lockA);
        registry.refresh(chestA);
        out.check("seal applied (lock_id + vanilla lock)",
                sealed && lockA.equals(Seals.lockId(chestA)) && Seals.vanillaLocked(chestA));
        int[] recorded = registry.chest(end, lockA);
        out.check("seal indexed and recorded in world data",
                registry.at(chestA) != null && recorded != null && recorded[0] == x && recorded[1] == y && recorded[2] == z);
        inventory(chestA).addItem(new ItemStack(Material.STICK, 3));

        BlockBreakEvent breakEvent = new BlockBreakEvent(chestA, null);
        seals.onBreak(breakEvent);
        out.check("mining a sealed chest is cancelled", breakEvent.isCancelled());

        Inventory hopperInventory = inventory(hopper);
        InventoryMoveItemEvent move = new InventoryMoveItemEvent(inventory(chestA), new ItemStack(Material.STICK),
                hopperInventory, false);
        Bukkit.getPluginManager().callEvent(move);
        out.check("hopper pull from a sealed chest is cancelled", move.isCancelled());

        // D: sealed chest for the explosion and the key opening.
        Block chestD = end.getBlockAt(x, y, z + 6);
        chestD.setType(Material.CHEST, false);
        UUID lockD = UUID.randomUUID();
        Seals.seal(chestD, lockD);
        registry.refresh(chestD);
        Block stone = end.getBlockAt(x + 1, y, z + 6);
        stone.setType(Material.STONE, false);
        List<Block> blast = new ArrayList<>(List.of(chestD, stone));
        SealListener.shield(blast);
        out.check("explosion block list drops the sealed chest only", !blast.contains(chestD) && blast.contains(stone));
        stone.setType(Material.AIR, false);
        end.createExplosion(new Location(end, x + 1.5, y + 0.5, z + 6.5), 2.0f, false, true);
        out.check("real explosion leaves the sealed chest", chestD.getType() == Material.CHEST
                && lockD.equals(Seals.lockId(chestD)));

        ItemStack wrong = ArchiveItems.key(UUID.randomUUID());
        ItemStack right = ArchiveItems.key(lockD);
        out.check("no key / wrong key does not match",
                SealListener.matchingHand(lockD, null, null) == SealListener.Hand.NONE
                        && SealListener.matchingHand(lockD, wrong, new ItemStack(Material.AIR)) == SealListener.Hand.NONE);
        out.check("matching key matches in either hand",
                SealListener.matchingHand(lockD, right, null) == SealListener.Hand.MAIN
                        && SealListener.matchingHand(lockD, wrong, right) == SealListener.Hand.OFF);
        boolean broken = seals.breakSeal(chestD, right);
        out.check("matching key breaks the seal for good (lock cleared, key spent, record erased)",
                broken && Seals.lockId(chestD) == null && !Seals.vanillaLocked(chestD)
                        && (right.isEmpty() || right.getAmount() == 0) && registry.chest(end, lockD) == null);
        BlockBreakEvent afterBreak = new BlockBreakEvent(chestD, null);
        seals.onBreak(afterBreak);
        out.check("an opened chest can be mined again", !afterBreak.isCancelled());

        // Keys on the ground.
        Location top = new Location(end, x + 0.5, y + 1.2, z + 0.5);
        Item key = end.dropItem(top, ArchiveItems.key(lockA));
        out.check("dropped key is invulnerable, fireproof and never despawns",
                key.isInvulnerable() && key.isUnlimitedLifetime() && key.isImmuneToFire() && key.isImmuneToExplosion());
        key.teleport(new Location(end, x + 0.5, end.getMinHeight() - 4, z + 0.5));
        module.keys().watch();
        out.check("key below the world returns to the top of its chest",
                key.isValid() && key.getLocation().distance(top) < 1.0);
        key.remove();

        out.check("removal causes: void/despawn/death/discard lose a key, pickup/unload/plugin do not",
                KeyKeeper.lost(EntityRemoveEvent.Cause.OUT_OF_WORLD) && KeyKeeper.lost(EntityRemoveEvent.Cause.DESPAWN)
                        && KeyKeeper.lost(EntityRemoveEvent.Cause.DEATH) && KeyKeeper.lost(EntityRemoveEvent.Cause.DISCARD)
                        && !KeyKeeper.lost(EntityRemoveEvent.Cause.PICKUP) && !KeyKeeper.lost(EntityRemoveEvent.Cause.UNLOAD)
                        && !KeyKeeper.lost(EntityRemoveEvent.Cause.PLUGIN) && !KeyKeeper.lost(EntityRemoveEvent.Cause.MERGE));
        Item copy = module.keys().respawn(ArchiveItems.key(lockA), end);
        out.check("a destroyed key is re-dropped on top of its chest, protected",
                copy.isValid() && copy.getLocation().distance(top) < 1.0 && copy.isInvulnerable());
        copy.remove();
        UUID lockX = UUID.randomUUID();
        registry.rememberDeath(end, lockX, x + 2, y - 2, z + 2);
        Location fallback = module.keys().home(lockX, end);
        out.check("a key whose chest is unknown returns to its guard's death spot, on the surface",
                fallback.getBlockX() == x + 2 && fallback.getBlockZ() == z + 2 && fallback.getBlockY() == y - 1);
        registry.erase(end, lockX);
        out.check("key song: pitch rises when closer, silent beyond range",
                KeySong.pitch(40, 48) < KeySong.pitch(5, 48) && KeySong.pitch(49, 48) < 0);

        // Guard arming and its death drop.
        StructureConfig config = module.config();
        Location guardAt = new Location(end, x + 4.5, y - 1, z + 3.5);
        Shulker guard = end.spawn(guardAt, Shulker.class);
        UUID lockG = UUID.randomUUID();
        GuardArming.arm(guard, ArchiveKind.LIBRARY, lockG, new int[] {x + 4, y - 1, z + 3}, config);
        var max = guard.getAttribute(Attribute.MAX_HEALTH);
        int[] home = GuardArming.home(guard);
        out.check("guard armed: watcher mark, lock id, home, purple, " + config.watcherHealth() + " HP, persistent",
                GuardArming.armedKind(guard) == ArchiveKind.LIBRARY && lockG.equals(GuardArming.lockId(guard))
                        && home != null && home[0] == x + 4 && guard.getColor() == DyeColor.PURPLE
                        && max != null && max.getValue() == config.watcherHealth()
                        && guard.getHealth() == config.watcherHealth() && guard.isPersistent());
        List<ItemStack> drops = new ArrayList<>();
        module.keys().onDeath(new EntityDeathEvent(guard, DamageSource.builder(DamageType.GENERIC).build(), drops));
        int shards = drops.stream().filter(ArchiveItems::isResonantShard).mapToInt(ItemStack::getAmount).sum();
        out.check("guard death drops its key and " + config.watcherShardsMin() + "-" + config.watcherShardsMax()
                        + " Resonant Shards (got " + shards + ")",
                drops.stream().anyMatch(stack -> ArchiveItems.isKeyFor(stack, lockG))
                        && shards >= config.watcherShardsMin() && shards <= config.watcherShardsMax());
        guard.remove();
        registry.erase(end, lockG);

        // C: unarmed vault chest + unarmed shulker -> repair pairs them.
        Block chestC = end.getBlockAt(x + 8, y, z);
        chestC.setType(Material.CHEST, false);
        setLoot(chestC, ArchiveKind.LIBRARY.lootTable());
        registry.refresh(chestC);
        SealRegistry.Spot pending = registry.at(chestC);
        Shulker raw = end.spawn(new Location(end, x + 8.5, y - 1, z + 6.5), Shulker.class);
        UUID repaired = pending == null ? null : module.repair().pairChest(pending);
        out.check("repair pairs an unarmed vault chest with the nearby shulker",
                repaired != null && repaired.equals(Seals.lockId(chestC)) && repaired.equals(GuardArming.lockId(raw))
                        && GuardArming.armedKind(raw) == ArchiveKind.LIBRARY);
        raw.remove();
        if (repaired != null) {
            registry.erase(end, repaired);
        }
        Seals.unseal(chestC);

        // B: plugin loot.
        Block chestB = end.getBlockAt(x + 4, y, z);
        chestB.setType(Material.CHEST, false);
        List<ItemStack> vault = fill(chestB, ArchiveKind.LIBRARY.lootTable());
        boolean blade = vault.stream().anyMatch(ArchiveItems::isBlade);
        long books = vault.stream().filter(stack -> ArchiveLoot.bookOf(stack) != null).count();
        out.check("vault loot has the Watcher's Blade and one archive book", blade && books == 1);
        out.info("vault loot: " + describe(vault));
        int vindicta = 0;
        for (int i = 0; i < 40; i++) {
            for (ItemStack stack : fill(chestB, ArchiveKind.TOWER.lootTable())) {
                if (ArchiveLoot.bookOf(stack) == BookRoll.Book.VINDICTA) {
                    vindicta++;
                }
            }
        }
        out.check("tower Vindicta book in 40 fills: " + vindicta + " (expect about "
                + Math.round(40 * config.towerVindictaChance()) + ")", vindicta >= 1 && vindicta <= 30);
        int cityBooks = 0;
        for (int i = 0; i < 100; i++) {
            for (ItemStack stack : fill(chestB, ArchiveLoot.END_CITY)) {
                if (ArchiveLoot.bookOf(stack) != null) {
                    cityBooks++;
                }
            }
        }
        out.info("end city treasure archive books in 100 fills: " + cityBooks + " (expect about "
                + Math.round(100 * config.endCityBookChance()) + ")");
        inventory(chestB).clear();

        // Clean the parts that are done; A and the hopper wait for the tick checks.
        for (Block block : List.of(chestB, chestC, chestD)) {
            if (block.getState(false) instanceof Container container) {
                container.getInventory().clear();
            }
            block.setType(Material.AIR, false);
        }
        waiting++;
        cleanup = () -> finishTicks(end, chestA, hopper, top, lockA);
        Bukkit.getScheduler().runTaskLater(module.plugin(), () -> {
            if (cleanup != null) {
                cleanup.run();
            }
        }, 30L);
        out.done("selftest");
    }

    private void finishTicks(World end, Block chestA, Block hopper, Location top, UUID lockA) {
        cleanup = null;
        Inventory hopperInventory = inventory(hopper);
        boolean hopperEmpty = hopperInventory == null || hopperInventory.isEmpty();
        boolean stillThere = inventory(chestA) != null && inventory(chestA).contains(Material.STICK, 3);
        record("real hopper under a sealed chest stays empty after "
                + (end.getGameTime() - startedAt) + " ticks", hopperEmpty && stillThere);
        if (inventory(chestA) != null) {
            inventory(chestA).clear();
        }
        if (hopperInventory != null) {
            hopperInventory.clear();
        }
        Seals.unseal(chestA);
        module.registry().erase(end, lockA);
        chestA.setType(Material.AIR, false);
        hopper.setType(Material.AIR, false);
        clear(end, BASE_X, BASE_Y, BASE_Z);
        module.registry().refresh(chestA);
        waiting--;
    }

    /** Disable path: removes the test site if the tick checks never ran. */
    void abort() {
        if (cleanup != null) {
            module.plugin().getLogger().info("selftest: server stopping before the tick checks ran; cleaning up");
            cleanup.run();
        }
    }

    // --- generation check -----------------------------------------------------

    void generate(CommandSender sender) {
        World end = end();
        if (end == null) {
            DebugRoot.say(sender, "FAIL no End world");
            return;
        }
        Out out = new Out(sender);
        for (ArchiveKind kind : ArchiveKind.values()) {
            Structure structure = Registry.STRUCTURE.get(NamespacedKey.fromString(kind.structure()));
            if (structure == null) {
                out.check(kind.structure() + " is registered", false);
                continue;
            }
            Location found = null;
            ThreadLocalRandom random = ThreadLocalRandom.current();
            for (int attempt = 0; attempt < 6 && found == null; attempt++) {
                double angle = random.nextDouble(Math.PI * 2);
                double radius = 12000 + random.nextInt(20000);
                Location origin = new Location(end, Math.cos(angle) * radius, 64, Math.sin(angle) * radius);
                StructureSearchResult result = end.locateNearestStructure(origin, structure, 48, false);
                if (result == null || result.getLocation() == null) {
                    continue;
                }
                Location at = result.getLocation();
                if (!end.isChunkGenerated(at.getBlockX() >> 4, at.getBlockZ() >> 4)) {
                    found = at;
                }
            }
            if (found == null) {
                out.check("an ungenerated " + kind.structure() + " was found", false);
                continue;
            }
            int cx = found.getBlockX() >> 4;
            int cz = found.getBlockZ() >> 4;
            int beforeChests = module.arming().chestsArmed();
            int beforeGuards = module.arming().guardsArmed();
            int beforeRepairs = module.repair().repairs();
            long started = System.nanoTime();
            List<Chunk> chunks = new ArrayList<>();
            // Synchronous on purpose: this is a console-only test, and ticks do
            // not advance while a burst of console commands is being answered.
            for (int dx = -3; dx <= 3; dx++) {
                for (int dz = -3; dz <= 3; dz++) {
                    chunks.add(end.getChunkAt(cx + dx, cz + dz));
                }
            }
            out.info("generated " + kind.structure() + " near " + found.getBlockX() + " " + found.getBlockZ()
                    + " (" + chunks.size() + " chunks in " + (System.nanoTime() - started) / 1_000_000 + " ms)");
            checkGenerated(out, end, kind, found, chunks, beforeChests, beforeGuards, beforeRepairs);
        }
        out.done("selftest gen");
    }

    private void checkGenerated(Out out, World end, ArchiveKind kind, Location where, List<Chunk> chunks,
                                int beforeChests, int beforeGuards, int beforeRepairs) {
        String name = kind == ArchiveKind.LIBRARY ? "library" : "tower";
        Block chest = null;
        for (Chunk chunk : chunks) {
            for (BlockState state : chunk.getTileEntities(block -> block.getType() == Material.CHEST, false)) {
                if (state instanceof TileState tile && Seals.kind(tile) == kind) {
                    chest = state.getBlock();
                }
            }
        }
        if (chest == null) {
            out.check("gen " + name + ": archive chest found near " + where.getBlockX() + " " + where.getBlockZ(), false);
            return;
        }
        UUID lockId = Seals.lockId(chest);
        out.check("gen " + name + ": chest " + StructureDebug.pos(chest) + " sealed (lock_id + vanilla lock)",
                lockId != null && Seals.vanillaLocked(chest));
        Shulker guard = null;
        for (Shulker shulker : end.getNearbyEntitiesByType(Shulker.class, chest.getLocation(), kind.pairRange() + 4)) {
            guard = shulker;
        }
        if (guard == null) {
            out.check("gen " + name + ": guard shulker found within " + (kind.pairRange() + 4) + " blocks", false);
            return;
        }
        int[] home = GuardArming.home(guard);
        var max = guard.getAttribute(Attribute.MAX_HEALTH);
        double expected = kind == ArchiveKind.LIBRARY ? module.config().watcherHealth() : module.config().sentryHealth();
        out.check("gen " + name + ": guard armed with the chest's lock id, home "
                        + (home == null ? "none" : home[0] + "," + home[1] + "," + home[2])
                        + " at " + guard.getLocation().getBlockX() + "," + guard.getLocation().getBlockY() + ","
                        + guard.getLocation().getBlockZ() + ", " + (max == null ? "?" : max.getValue()) + " HP",
                GuardArming.armedKind(guard) == kind && lockId != null && lockId.equals(GuardArming.lockId(guard))
                        && home != null && max != null && max.getValue() == expected
                        && guard.getColor() == DyeColor.PURPLE);
        int chests = module.arming().chestsArmed() - beforeChests;
        int guards = module.arming().guardsArmed() - beforeGuards;
        int repairs = module.repair().repairs() - beforeRepairs;
        out.check("gen " + name + ": armed during generation (transformer chests +" + chests + ", guards +" + guards
                + ", repairs +" + repairs + ")", chests >= 1 && guards >= 1 && repairs == 0);
        int[] recorded = module.registry().chest(end, lockId);
        out.check("gen " + name + ": seal recorded in world data", recorded != null && recorded[0] == chest.getX());
        checkBound(out, end, kind, name, chest);
        if (home != null) {
            reportFoundation(out, end, kind, name, home);
        }
    }

    /** Template mobs each building must carry (DESIGN 2.1): custodians, scribes. */
    static final int[] BOUND_EXPECTED = {2, 1};

    private void checkBound(Out out, World end, ArchiveKind kind, String name, Block chest) {
        int radius = kind == ArchiveKind.LIBRARY ? 40 : 24;
        Location at = chest.getLocation().add(0.5, 0.5, 0.5);
        int custodians = 0;
        int scribes = 0;
        int wrong = 0;
        StringBuilder where = new StringBuilder();
        for (Mob mob : end.getNearbyEntitiesByType(Mob.class, at, radius)) {
            String id = mob.getPersistentDataContainer().get(StructureKeys.ENEMY, PersistentDataType.STRING);
            if (id == null) {
                continue;
            }
            boolean template = mob.isPersistent() && !mob.getRemoveWhenFarAway()
                    && !(mob instanceof Ageable ageable && !ageable.isAdult());
            if ("custodian".equals(id) && mob instanceof Zombie && template) {
                custodians++;
            } else if ("scribe".equals(id) && mob instanceof Evoker && template) {
                scribes++;
            } else {
                wrong++;
            }
            Location loc = mob.getLocation();
            where.append(where.isEmpty() ? "" : ", ").append(id).append(" @")
                    .append(loc.getBlockX() - chest.getX()).append(',')
                    .append(loc.getBlockY() - chest.getY()).append(',')
                    .append(loc.getBlockZ() - chest.getZ());
        }
        out.info("gen " + name + ": Bound near the chest (offsets from it): " + (where.isEmpty() ? "none" : where));
        out.check("gen " + name + ": template Bound " + custodians + " custodian (Zombie) + " + scribes
                        + " scribe (Evoker) with violetarchive:enemy, persistent, adult (expect "
                        + BOUND_EXPECTED[0] + " + " + BOUND_EXPECTED[1] + ", other " + wrong + ")",
                custodians == BOUND_EXPECTED[0] && scribes == BOUND_EXPECTED[1] && wrong == 0);
    }

    /**
     * How many columns under the arena (library, 23x23 round the Watcher) or
     * the plinth (tower, 13x13 round the Sentry) have terrain right under the
     * template's bottom layer. Information only: it depends on the island.
     */
    private static void reportFoundation(Out out, World end, ArchiveKind kind, String name, int[] home) {
        int half = kind == ArchiveKind.LIBRARY ? 11 : 6;
        int bottom = home[1] - (kind == ArchiveKind.LIBRARY ? 4 : 21);
        int solid = 0;
        int total = 0;
        for (int dx = -half; dx <= half; dx++) {
            for (int dz = -half; dz <= half; dz++) {
                total++;
                if (end.getBlockAt(home[0] + dx, bottom - 1, home[2] + dz).getType().isSolid()) {
                    solid++;
                }
            }
        }
        out.info("gen " + name + ": " + solid + "/" + total + " foundation columns stand on terrain (bottom y "
                + bottom + ")");
    }

    // --- report -----------------------------------------------------------------

    void report(CommandSender sender) {
        if (later.isEmpty() && waiting == 0) {
            DebugRoot.say(sender, "selftest-report: nothing recorded yet");
            return;
        }
        for (String line : later) {
            DebugRoot.say(sender, line);
        }
        if (waiting > 0) {
            DebugRoot.say(sender, "selftest-report: " + waiting + " check group(s) still running");
        } else {
            later.clear();
        }
    }

    private void record(String what, boolean ok) {
        String line = (ok ? "PASS " : "FAIL ") + what;
        later.add(line);
        module.plugin().getLogger().info("selftest " + line);
    }

    // --- helpers ------------------------------------------------------------------

    private static void clear(World end, int x, int y, int z) {
        for (int dx = -1; dx <= 9; dx++) {
            for (int dy = -2; dy <= 3; dy++) {
                for (int dz = -1; dz <= 8; dz++) {
                    Block block = end.getBlockAt(x + dx, y + dy, z + dz);
                    if (block.getState(false) instanceof Container container) {
                        container.getInventory().clear();
                    }
                    if (block.getState(false) instanceof TileState tile && Seals.lockId(tile) != null) {
                        Seals.unseal(block);
                    }
                    block.setType(Material.AIR, false);
                }
            }
        }
    }

    private static Inventory inventory(Block block) {
        return block.getState(false) instanceof Container container ? container.getInventory() : null;
    }

    private static void setLoot(Block block, String key) {
        LootTable table = Bukkit.getLootTable(NamespacedKey.fromString(key));
        BlockState state = block.getState();
        if (table != null && state instanceof Lootable lootable) {
            lootable.setLootTable(table, ThreadLocalRandom.current().nextLong());
            state.update(true, false);
        }
    }

    /** Sets a loot table, lets the game unpack it (fires LootGenerateEvent) and returns the result. */
    private static List<ItemStack> fill(Block block, String key) {
        Inventory before = inventory(block);
        if (before != null) {
            before.clear();
        }
        setLoot(block, key);
        Inventory inventory = inventory(block);
        List<ItemStack> items = new ArrayList<>();
        if (inventory == null) {
            return items;
        }
        inventory.getItem(0);
        for (ItemStack stack : inventory.getContents()) {
            if (stack != null && !stack.isEmpty()) {
                items.add(stack.clone());
            }
        }
        inventory.clear();
        return items;
    }

    private static String describe(List<ItemStack> items) {
        StringBuilder text = new StringBuilder();
        for (ItemStack stack : items) {
            String name = ArchiveItems.isBlade(stack) ? "watchers_blade"
                    : ArchiveLoot.bookOf(stack) != null ? ArchiveLoot.bookOf(stack).name().toLowerCase() + "_book"
                    : stack.getType().name().toLowerCase();
            text.append(text.isEmpty() ? "" : ", ").append(stack.getAmount()).append(' ').append(name);
        }
        return text.toString();
    }

    /** Collects PASS/FAIL lines for one command and prints a summary. */
    private static final class Out {
        private final CommandSender sender;
        private int passed;
        private int failed;

        Out(CommandSender sender) {
            this.sender = sender;
        }

        void check(String what, boolean ok) {
            if (ok) {
                passed++;
            } else {
                failed++;
            }
            DebugRoot.say(sender, (ok ? "PASS " : "FAIL ") + what);
        }

        void info(String text) {
            DebugRoot.say(sender, "INFO " + text);
        }

        void done(String name) {
            DebugRoot.say(sender, name + ": " + passed + " passed, " + failed + " failed");
        }
    }
}
