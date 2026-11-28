package violetarchive.world;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Shulker;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Vector;
import violetarchive.Keys;
import violetarchive.debug.DebugRoot;
import violetarchive.world.forest.ForestBiome;
import violetarchive.world.forest.ForestNoise;
import violetarchive.world.sentry.SentryBrain;
import violetarchive.world.shardling.Shardling;

/**
 * {@code /violetarchive world ...}: admin tools. Player forms act where the
 * admin stands or looks; console forms use a test pad far out in the End
 * (see {@link WorldSelfTest#TEST_X}).
 */
final class WorldDebug {
    private WorldDebug() {
    }

    static void register(LiteralArgumentBuilder<CommandSourceStack> node, WorldModule module) {
        node.executes(ctx -> reply(ctx.getSource(),
                        "locate forest, tp forest, spawn shardling [n], spawn sentry, wake, inspect, selftest, selftest-report"))
                .then(Commands.literal("locate")
                        .then(Commands.literal("forest").executes(ctx -> forest(ctx.getSource(), false))))
                .then(Commands.literal("tp")
                        .then(Commands.literal("forest").executes(ctx -> forest(ctx.getSource(), true))))
                .then(Commands.literal("spawn")
                        .then(Commands.literal("shardling")
                                .executes(ctx -> spawnShardlings(ctx.getSource(), module, 1))
                                .then(Commands.argument("n", IntegerArgumentType.integer(1, 12))
                                        .executes(ctx -> spawnShardlings(ctx.getSource(), module,
                                                IntegerArgumentType.getInteger(ctx, "n")))))
                        .then(Commands.literal("sentry").executes(ctx -> spawnSentry(ctx.getSource(), module))))
                .then(Commands.literal("wake").executes(ctx -> wake(ctx.getSource(), module)))
                .then(Commands.literal("inspect").executes(ctx -> inspect(ctx.getSource(), module)))
                .then(Commands.literal("selftest").executes(ctx -> {
                    guarded(ctx.getSource(), module, sender -> WorldSelfTest.run(module, sender));
                    return 1;
                }))
                .then(Commands.literal("selftest-report").executes(ctx -> {
                    guarded(ctx.getSource(), module, sender -> WorldSelfTest.report(module, sender));
                    return 1;
                }));
    }

    private static int reply(CommandSourceStack source, String text) {
        DebugRoot.say(source.getSender(), text);
        return 1;
    }

    private static void guarded(CommandSourceStack source, WorldModule module, Consumer<CommandSender> action) {
        CommandSender sender = source.getSender();
        if (!module.enabled()) {
            DebugRoot.say(sender, "world module is not enabled");
            return;
        }
        try {
            action.accept(sender);
        } catch (RuntimeException exception) {
            DebugRoot.say(sender, "FAIL exception " + exception);
            module.plugin().getLogger().warning("violetarchive world debug failed: " + exception);
        }
    }

    static World end() {
        for (World world : Bukkit.getWorlds()) {
            if (world.getEnvironment() == World.Environment.THE_END) {
                return world;
            }
        }
        return null;
    }

    // ---- locate / tp forest ----

    private static int forest(CommandSourceStack source, boolean teleport) {
        CommandSender sender = source.getSender();
        World end = end();
        if (end == null) {
            return reply(source, "no End world is loaded");
        }
        Player player = sender instanceof Player p ? p : null;
        if (teleport && player == null) {
            return reply(source, "tp forest needs a player");
        }
        int preferX = player != null && player.getWorld() == end ? player.getLocation().getBlockX() : 0;
        int preferZ = player != null && player.getWorld() == end ? player.getLocation().getBlockZ() : 0;
        List<int[]> chunks = forestChunks(end.getSeed(), preferX, preferZ);
        if (chunks.isEmpty()) {
            return reply(source, "no forest cell found within 280 chunks");
        }
        int[] first = chunks.getFirst();
        long cx = first[0] * 16L + 8L;
        long cz = first[1] * 16L + 8L;
        reply(source, "forest chunk " + first[0] + " " + first[1] + " block " + cx + " " + cz
                + " origin-distance " + Math.round(Math.hypot(cx, cz)));
        if (teleport) {
            tryChunk(player, end, chunks, 0);
        }
        return 1;
    }

    /** Loads candidate chunks one by one (async) until one has ground, then teleports there. */
    private static void tryChunk(Player player, World end, List<int[]> chunks, int index) {
        if (index >= chunks.size() || !player.isOnline()) {
            DebugRoot.say(player, "forest chunks had no ground");
            return;
        }
        int[] chunk = chunks.get(index);
        end.getChunkAtAsync(chunk[0], chunk[1]).thenAccept(loaded -> {
            int x = chunk[0] * 16 + 8;
            int z = chunk[1] * 16 + 8;
            int y = end.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING);
            Material surface = end.getBlockAt(x, y, z).getType();
            if (surface.isAir() || y <= end.getMinHeight()) {
                tryChunk(player, end, chunks, index + 1);
                return;
            }
            player.teleportAsync(new Location(end, x + 0.5, y + 1, z + 0.5)).thenAccept(moved ->
                    DebugRoot.say(player, "forest surface " + surface.name().toLowerCase()
                            + " biome " + ForestBiome.name(end.getBiome(x, y, z))
                            + " at " + x + " " + (y + 1) + " " + z + " teleport " + moved));
        });
    }

    static List<int[]> forestChunks(long seed, int preferX, int preferZ) {
        List<int[]> found = new ArrayList<>();
        int originX = preferX >> 4;
        int originZ = preferZ >> 4;
        for (int radius = 0; radius <= 280 && found.size() < 8; radius++) {
            for (int dx = -radius; dx <= radius && found.size() < 8; dx++) {
                for (int dz = -radius; dz <= radius && found.size() < 8; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) {
                        continue;
                    }
                    if (ForestNoise.isForestChunk(seed, originX + dx, originZ + dz)) {
                        found.add(new int[] {originX + dx, originZ + dz});
                    }
                }
            }
        }
        found.sort(Comparator.comparingLong(c -> {
            long dx = c[0] * 16L + 8L - preferX;
            long dz = c[1] * 16L + 8L - preferZ;
            return dx * dx + dz * dz;
        }));
        return found;
    }

    // ---- spawn / wake ----

    /** Ground spot about three blocks in front of a player, or the console test pad. */
    private static Location spot(CommandSender sender, WorldModule module) {
        if (sender instanceof Player player) {
            Vector dir = player.getLocation().getDirection().setY(0);
            if (dir.lengthSquared() < 1e-4) {
                dir = new Vector(0, 0, 1);
            }
            Location at = player.getLocation().add(dir.normalize().multiply(3));
            Block ground = at.getBlock();
            for (int i = 0; i < 4 && ground.isPassable() && ground.getY() > at.getWorld().getMinHeight(); i++) {
                ground = ground.getRelative(BlockFace.DOWN);
            }
            return ground.getLocation().add(0.5, 1, 0.5);
        }
        return WorldSelfTest.consolePad(module);
    }

    private static int spawnShardlings(CommandSourceStack source, WorldModule module, int count) {
        guarded(source, module, sender -> {
            Location at = spot(sender, module);
            if (at == null) {
                DebugRoot.say(sender, "no End world for the console test pad");
                return;
            }
            Player target = sender instanceof Player p ? p : null;
            int made = 0;
            for (int i = 0; i < count; i++) {
                Location each = at.clone().add((i % 3 - 1) * 0.8, 0, (i / 3) * 0.8);
                if (module.shardlings().spawn(each, target) != null) {
                    made++;
                }
            }
            DebugRoot.say(sender, "spawned " + made + "/" + count + " shardlings at "
                    + at.getBlockX() + " " + at.getBlockY() + " " + at.getBlockZ()
                    + (made < count ? " (spawn refused: peaceful or another plugin)" : ""));
        });
        return 1;
    }

    private static int spawnSentry(CommandSourceStack source, WorldModule module) {
        guarded(source, module, sender -> {
            Location at = spot(sender, module);
            if (at == null) {
                DebugRoot.say(sender, "no End world for the console test pad");
                return;
            }
            Shulker shulker = spawnSentryAt(at);
            SentryBrain brain = module.sentries().install(shulker);
            int[] home = brain.home();
            DebugRoot.say(sender, "sentry " + shulker.getUniqueId().toString().substring(0, 8)
                    + " home " + home[0] + " " + home[1] + " " + home[2]);
        });
        return 1;
    }

    static Shulker spawnSentryAt(Location at) {
        Location block = at.getBlock().getLocation().add(0.5, 0, 0.5);
        return at.getWorld().spawn(block, Shulker.class, s -> {
            s.getPersistentDataContainer().set(Keys.SENTRY, PersistentDataType.BYTE, (byte) 1);
            s.setAttachedFace(BlockFace.DOWN);
            s.setColor(org.bukkit.DyeColor.PURPLE);
        });
    }

    private static int wake(CommandSourceStack source, WorldModule module) {
        guarded(source, module, sender -> {
            if (!(sender instanceof Player player)) {
                DebugRoot.say(sender, "wake needs a player looking at a block");
                return;
            }
            Block block = player.getTargetBlockExact(8);
            if (block == null) {
                DebugRoot.say(sender, "look at a block within 8");
                return;
            }
            module.shardlings().wake(block, player);
            DebugRoot.say(sender, "waking the grove at " + block.getX() + " " + block.getY() + " " + block.getZ());
        });
        return 1;
    }

    // ---- inspect ----

    private static int inspect(CommandSourceStack source, WorldModule module) {
        guarded(source, module, sender -> {
            long now = Bukkit.getCurrentTick();
            Location from = sender instanceof Player p ? p.getLocation() : null;
            Entity nearest = null;
            double best = Double.MAX_VALUE;
            List<Entity> all = new ArrayList<>();
            module.shardlings().live().forEach(s -> all.add(s.mite()));
            module.sentries().brains().forEach(b -> all.add(b.shulker()));
            for (Entity e : all) {
                if (from == null) {
                    nearest = nearest == null ? e : nearest;
                    continue;
                }
                if (e.getWorld() != from.getWorld()) {
                    continue;
                }
                double d = e.getLocation().distanceSquared(from);
                if (d < best && d <= 64 * 64) {
                    best = d;
                    nearest = e;
                }
            }
            DebugRoot.say(sender, "live shardlings " + module.shardlings().live().size()
                    + ", sentries " + module.sentries().brains().size());
            if (nearest == null) {
                DebugRoot.say(sender, "no custom enemy nearby");
                return;
            }
            Shardling s = module.shardlings().get(nearest);
            if (s != null) {
                var tokens = module.shardlings().tokens();
                String target = s.mite().getTarget() == null ? "-" : s.mite().getTarget().getName();
                DebugRoot.say(sender, "shardling " + s.state()
                        + " hp " + Math.round(s.mite().getHealth()) + " poise " + Math.round(s.poise().fraction() * 100) + "%"
                        + " target " + target + " token " + tokens.holds(s.mite().getUniqueId())
                        + (s.mite().getTarget() == null ? "" : " lunging-at-target "
                        + tokens.holderCount(s.mite().getTarget().getUniqueId()) + "/" + tokens.maxHolders()
                        + " since-telegraph " + tokens.sinceLastGrant(s.mite().getTarget().getUniqueId(), now))
                        + " passenger " + !s.mite().getPassengers().isEmpty()
                        + " at " + pos(s.mite().getLocation()));
                return;
            }
            SentryBrain b = module.sentries().brain(nearest);
            if (b != null) {
                DebugRoot.say(sender, b.describe(now) + " at " + pos(b.shulker().getLocation()));
            }
        });
        return 1;
    }

    static String pos(Location at) {
        return at.getBlockX() + " " + at.getBlockY() + " " + at.getBlockZ();
    }
}
