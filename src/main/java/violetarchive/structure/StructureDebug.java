package violetarchive.structure;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.TileState;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.generator.structure.Structure;
import org.bukkit.inventory.ItemStack;
import org.bukkit.loot.LootTable;
import org.bukkit.loot.Lootable;
import org.bukkit.util.StructureSearchResult;
import violetarchive.debug.DebugRoot;
import violetarchive.item.ArchiveItems;

/**
 * {@code /violetarchive structure ...} (admin only):
 * {@code locate|tp library|tower}, {@code give key}, {@code loot <table> [count]},
 * {@code inspect}, {@code repair}, {@code selftest [gen]}, {@code selftest-report}.
 */
final class StructureDebug {
    static final List<String> TABLES = List.of(
            "swords", "bows", "armor", "tools", "depths", "mending", "curses", "supplies", "vault", "tower", "end_city");
    private static final int LOCATE_RADIUS_CHUNKS = 96;

    private final StructureModule module;
    private final SelfTest selfTest;

    StructureDebug(StructureModule module) {
        this.module = module;
        this.selfTest = new SelfTest(module);
    }

    void build(LiteralArgumentBuilder<CommandSourceStack> node) {
        for (String verb : List.of("locate", "tp")) {
            LiteralArgumentBuilder<CommandSourceStack> sub = Commands.literal(verb);
            for (ArchiveKind kind : ArchiveKind.values()) {
                String name = kind == ArchiveKind.LIBRARY ? "library" : "tower";
                sub.then(Commands.literal(name).executes(ctx -> player(ctx.getSource(),
                        player -> locate(player, kind, "tp".equals(verb)))));
            }
            node.then(sub);
        }
        node.then(Commands.literal("give").then(Commands.literal("key")
                .executes(ctx -> player(ctx.getSource(), this::giveKey))));
        node.then(Commands.literal("loot").then(Commands.argument("table", StringArgumentType.word())
                .suggests((ctx, builder) -> {
                    TABLES.forEach(builder::suggest);
                    return builder.buildFuture();
                })
                .executes(ctx -> player(ctx.getSource(), player ->
                        loot(player, StringArgumentType.getString(ctx, "table"), 1)))
                .then(Commands.argument("count", IntegerArgumentType.integer(1, 16))
                        .executes(ctx -> player(ctx.getSource(), player -> loot(player,
                                StringArgumentType.getString(ctx, "table"),
                                IntegerArgumentType.getInteger(ctx, "count")))))));
        node.then(Commands.literal("inspect").executes(ctx -> any(ctx.getSource(), this::inspect)));
        node.then(Commands.literal("repair").executes(ctx -> any(ctx.getSource(), sender -> {
            int[] done = module.repair().repairLoaded();
            DebugRoot.say(sender, "repair: sealed " + done[0] + " chest(s), armed " + done[1] + " guard(s); "
                    + stats());
        })));
        node.then(Commands.literal("selftest")
                .executes(ctx -> any(ctx.getSource(), selfTest::run))
                .then(Commands.literal("gen").executes(ctx -> any(ctx.getSource(), selfTest::generate))));
        node.then(Commands.literal("selftest-report").executes(ctx -> any(ctx.getSource(), selfTest::report)));
    }

    void abort() {
        selfTest.abort();
    }

    // --- subcommands ---------------------------------------------------------

    private void locate(Player player, ArchiveKind kind, boolean teleport) {
        World end = SelfTest.end();
        if (end == null) {
            DebugRoot.say(player, "no End world is loaded");
            return;
        }
        Structure structure = Registry.STRUCTURE.get(NamespacedKey.fromString(kind.structure()));
        if (structure == null) {
            DebugRoot.say(player, kind.structure() + " is not in the structure registry");
            return;
        }
        Location origin = player.getWorld().equals(end)
                ? player.getLocation()
                : new Location(end, player.getLocation().getX(), 64, player.getLocation().getZ());
        StructureSearchResult result = end.locateNearestStructure(origin, structure, LOCATE_RADIUS_CHUNKS, false);
        if (result == null || result.getLocation() == null) {
            DebugRoot.say(player, kind.structure() + " not found within " + LOCATE_RADIUS_CHUNKS + " chunks");
            return;
        }
        Location found = result.getLocation();
        int x = found.getBlockX();
        int z = found.getBlockZ();
        DebugRoot.say(player, kind.structure() + " at " + x + " ~ " + z + " ("
                + Math.round(Math.hypot(x - origin.getX(), z - origin.getZ())) + " blocks away)");
        if (!teleport) {
            return;
        }
        end.getChunkAtAsync(x >> 4, z >> 4).thenAccept(chunk -> {
            int y = end.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
            if (y <= end.getMinHeight()) {
                y = 80;
            }
            player.teleportAsync(new Location(end, x + 0.5, y + 1, z + 0.5))
                    .thenAccept(moved -> DebugRoot.say(player, "teleport " + (moved ? "done" : "failed")));
        });
    }

    private void giveKey(Player player) {
        Block chest = placeInFront(player, 2, Material.CHEST);
        if (chest == null) {
            DebugRoot.say(player, "no room for a test chest here");
            return;
        }
        UUID lockId = UUID.randomUUID();
        if (!Seals.seal(chest, lockId)) {
            DebugRoot.say(player, "the chest did not take the seal");
            return;
        }
        module.registry().refresh(chest);
        ItemStack key = ArchiveItems.key(lockId);
        ArchiveItems.render(key, player.locale(), module.plugin().translations());
        Map<Integer, ItemStack> left = player.getInventory().addItem(key);
        left.values().forEach(extra -> player.getWorld().dropItem(player.getLocation(), extra));
        DebugRoot.say(player, "sealed chest " + pos(chest) + " lock " + lockId + "; key given");
    }

    private void loot(Player player, String name, int count) {
        String key = "end_city".equals(name) ? ArchiveLoot.END_CITY : "violetarchive:archive/" + name;
        LootTable table = Bukkit.getLootTable(NamespacedKey.fromString(key));
        if (table == null) {
            DebugRoot.say(player, "no loot table " + key + " (try: " + String.join(", ", TABLES) + ")");
            return;
        }
        BlockFace face = player.getFacing();
        BlockFace side = switch (face) {
            case NORTH -> BlockFace.EAST;
            case SOUTH -> BlockFace.WEST;
            case EAST -> BlockFace.SOUTH;
            default -> BlockFace.NORTH;
        };
        Block first = player.getLocation().getBlock().getRelative(face, 2);
        for (int i = 0; i < count; i++) {
            Block block = first.getRelative(side, i);
            block.setType(Material.CHEST, false);
            BlockState state = block.getState();
            if (state instanceof Lootable lootable) {
                lootable.setLootTable(table, player.getWorld().getSeed() + i * 31L + System.nanoTime());
                state.update(true, false);
            }
        }
        DebugRoot.say(player, count + " chest(s) of " + key + " from " + pos(first));
    }

    private void inspect(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            DebugRoot.say(sender, stats());
            return;
        }
        Block block = player.getTargetBlockExact(8);
        if (block == null) {
            DebugRoot.say(player, "look at a block within 8; " + stats());
            return;
        }
        StringBuilder line = new StringBuilder(block.getType().name().toLowerCase()).append(' ').append(pos(block));
        if (block.getState(false) instanceof TileState tile) {
            UUID lockId = Seals.lockId(tile);
            ArchiveKind kind = Seals.kind(tile);
            line.append(" seal=").append(lockId == null ? "none" : lockId)
                    .append(" vanilla-lock=").append(Seals.vanillaLocked(block))
                    .append(" archive=").append(kind == null ? "-" : kind.name().toLowerCase())
                    .append(" pending=").append(Seals.pending(tile))
                    .append(" indexed=").append(module.registry().at(block) != null);
            if (tile instanceof Lootable lootable && lootable.getLootTable() != null) {
                line.append(" loot=").append(lootable.getLootTable().getKey());
            }
            if (lockId != null) {
                int[] recorded = module.registry().chest(block.getWorld(), lockId);
                line.append(" recorded=").append(recorded == null ? "no" : recorded[0] + "," + recorded[1] + "," + recorded[2])
                        .append(" guard-died=").append(module.registry().guardDied(block.getWorld(), lockId));
            }
        }
        DebugRoot.say(player, line.toString());
        ItemStack hand = player.getInventory().getItemInMainHand();
        if (ArchiveItems.isKey(hand)) {
            UUID lockId = ArchiveItems.lockId(hand);
            int[] chest = module.registry().chest(player.getWorld(), lockId);
            DebugRoot.say(player, "held key " + lockId + (chest == null ? " (seal unknown here)"
                    : " seal at " + chest[0] + " " + chest[1] + " " + chest[2] + ", "
                    + Math.round(player.getLocation().distance(new Location(player.getWorld(), chest[0], chest[1], chest[2])))
                    + " blocks"));
        }
    }

    String stats() {
        int sealed = 0;
        int pending = 0;
        for (SealRegistry.Spot spot : module.registry().loadedSpots()) {
            if (spot.lockId() == null) {
                pending++;
            } else {
                sealed++;
            }
        }
        StringBuilder text = new StringBuilder("loaded seals " + sealed + ", pending " + pending
                + ", tracked keys " + module.keys().trackedCount() + "; recorded:");
        for (World world : Bukkit.getWorlds()) {
            text.append(' ').append(world.getName()).append('=').append(module.registry().recorded(world));
        }
        return text.toString();
    }

    // --- helpers --------------------------------------------------------------

    private Block placeInFront(Player player, int distance, Material type) {
        Block block = player.getLocation().getBlock().getRelative(player.getFacing(), distance);
        World world = block.getWorld();
        if (block.getY() <= world.getMinHeight() || block.getY() >= world.getMaxHeight() - 1) {
            return null;
        }
        Block ground = block.getRelative(BlockFace.DOWN);
        if (!ground.getType().isSolid()) {
            ground.setType(Material.END_STONE, false);
        }
        block.setType(type, false);
        block.getRelative(BlockFace.UP).setType(Material.AIR, false);
        return block;
    }

    static String pos(Block block) {
        return block.getX() + " " + block.getY() + " " + block.getZ();
    }

    private int player(CommandSourceStack source, Consumer<Player> action) {
        if (!(source.getSender() instanceof Player player)) {
            DebugRoot.say(source.getSender(), "a player has to run this");
            return 0;
        }
        return any(source, sender -> action.accept(player));
    }

    private int any(CommandSourceStack source, Consumer<CommandSender> action) {
        CommandSender sender = source.getSender();
        if (module.plugin() == null || !module.plugin().isEnabled()) {
            DebugRoot.say(sender, "plugin is not enabled");
            return 0;
        }
        try {
            action.accept(sender);
        } catch (RuntimeException exception) {
            DebugRoot.say(sender, "error " + exception.getClass().getSimpleName() + ": " + exception.getMessage());
            module.plugin().getLogger().log(Level.WARNING, "structure debug command failed", exception);
        }
        return 1;
    }
}
