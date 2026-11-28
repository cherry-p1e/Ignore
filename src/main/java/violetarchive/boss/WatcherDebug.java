package violetarchive.boss;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.BlockFace;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Shulker;
import org.bukkit.persistence.PersistentDataType;
import violetarchive.Keys;
import violetarchive.debug.DebugRoot;

/**
 * {@code /violetarchive watcher ...}: admin tools. {@code spawn},
 * {@code trigger hurl|slam|wave|stagger|phase}, {@code inspect}, {@code reset},
 * {@code selftest} and {@code selftest-report}. Replies go to the admin only.
 */
final class WatcherDebug {
    /** Health given to debug-spawned watchers (real ones get theirs from the structure module). */
    static final double TEST_HEALTH = 80;
    private final WatcherModule module;
    private WatcherSelfTest selfTest;

    WatcherDebug(WatcherModule module) {
        this.module = module;
    }

    void build(LiteralArgumentBuilder<CommandSourceStack> node) {
        node.executes(ctx -> say(ctx.getSource(), "spawn, trigger hurl|slam|wave|stagger|phase, inspect, reset, selftest, selftest-report"));
        node.then(Commands.literal("spawn").executes(ctx -> spawn(ctx.getSource())));
        LiteralArgumentBuilder<CommandSourceStack> trigger = Commands.literal("trigger");
        for (String what : new String[] {"hurl", "slam", "wave", "stagger", "phase"}) {
            trigger.then(Commands.literal(what).executes(ctx -> trigger(ctx.getSource(), what)));
        }
        node.then(trigger);
        node.then(Commands.literal("inspect").executes(ctx -> {
            Encounter e = nearest(ctx.getSource());
            return say(ctx.getSource(), e == null ? "no watcher loaded" : e.describe());
        }));
        node.then(Commands.literal("reset").executes(ctx -> {
            Encounter e = nearest(ctx.getSource());
            if (e == null) {
                return say(ctx.getSource(), "no watcher loaded");
            }
            e.reset();
            return say(ctx.getSource(), "reset: " + e.describe());
        }));
        node.then(Commands.literal("selftest").executes(ctx -> {
            if (selfTest != null && !selfTest.done()) {
                return say(ctx.getSource(), "selftest already running");
            }
            selfTest = new WatcherSelfTest(module);
            return say(ctx.getSource(), selfTest.start());
        }));
        node.then(Commands.literal("selftest-report").executes(ctx -> {
            if (selfTest == null) {
                return say(ctx.getSource(), "no selftest run");
            }
            for (String line : selfTest.report()) {
                say(ctx.getSource(), line);
            }
            return 1;
        }));
    }

    void shutdown() {
        if (selfTest != null) {
            selfTest.abort();
        }
    }

    private static int say(CommandSourceStack source, String text) {
        CommandSender sender = source.getSender();
        DebugRoot.say(sender, text);
        return 1;
    }

    private Encounter nearest(CommandSourceStack source) {
        Location at = source.getLocation();
        Entity executor = source.getExecutor();
        if (executor != null) {
            at = executor.getLocation();
        }
        Encounter e = at == null ? null : module.nearest(at);
        if (e == null) {
            for (Encounter any : module.known()) {
                if (any.watcher().isValid()) {
                    return any;
                }
            }
        }
        return e;
    }

    private int trigger(CommandSourceStack source, String what) {
        Encounter e = nearest(source);
        if (e == null) {
            return say(source, "no watcher loaded");
        }
        switch (what) {
            case "hurl" -> say(source, "hurl " + (e.force(AttackKind.HURL) ? "started" : "refused (no liftable block or phase shift)"));
            case "slam" -> say(source, "slam " + (e.force(AttackKind.SLAM) ? "started" : "refused (phase shift)"));
            case "wave" -> say(source, "wave " + (e.force(AttackKind.WAVE) ? "started" : "refused (phase shift)"));
            case "stagger" -> {
                e.poiseHit(null, Double.POSITIVE_INFINITY);
                say(source, "stagger: " + e.state());
            }
            case "phase" -> {
                e.forcePhaseShift();
                say(source, "phase shift: " + e.state());
            }
            default -> say(source, "unknown trigger");
        }
        return 1;
    }

    private int spawn(CommandSourceStack source) {
        Entity executor = source.getExecutor();
        Location base;
        if (executor instanceof Player player) {
            BlockFace face = player.getFacing();
            Location l = player.getLocation();
            base = new Location(l.getWorld(), l.getBlockX() + face.getModX() * 7, l.getBlockY(), l.getBlockZ() + face.getModZ() * 7);
        } else {
            World end = WatcherSelfTest.endWorld();
            if (end == null) {
                return say(source, "spawn failed: no End world loaded");
            }
            base = new Location(end, 6200, 70, 6200);
            end.getChunkAt(base).addPluginChunkTicket(module.plugin());
        }
        if (base.getBlockY() - 1 <= base.getWorld().getMinHeight() || base.getBlockY() + 4 >= base.getWorld().getMaxHeight()) {
            return say(source, "spawn failed: height");
        }
        for (Shulker old : base.getWorld().getNearbyEntitiesByType(Shulker.class, base.clone().add(0.5, 0.5, 0.5), 1.5)) {
            Encounter stale = module.encounter(old);
            if (stale != null) {
                module.forget(stale, false);
            }
            old.remove();
        }
        buildPad(base, 5, Material.END_STONE_BRICKS);
        Shulker shulker = spawnWatcher(base);
        Encounter e = module.register(shulker);
        e.activate();
        return say(source, "spawned " + e.describe());
    }

    /** A square pad (radius r) of {@code floor} one below {@code base}, cleared above, with a few purpur blocks to throw. */
    static void buildPad(Location base, int r, Material floor) {
        buildPad(base, r, 1, floor);
    }

    /** As {@link #buildPad(Location, int, Material)} but {@code depth} blocks thick and cleared 7 high. */
    static void buildPad(Location base, int r, int depth, Material floor) {
        World world = base.getWorld();
        int x = base.getBlockX();
        int y = base.getBlockY();
        int z = base.getBlockZ();
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                for (int dy = 1; dy <= depth; dy++) {
                    world.getBlockAt(x + dx, y - dy, z + dz).setType(floor, false);
                }
                for (int dy = 0; dy <= (depth > 1 ? 7 : 4); dy++) {
                    world.getBlockAt(x + dx, y + dy, z + dz).setType(Material.AIR, false);
                }
            }
        }
        if (floor == Material.END_STONE_BRICKS) {
            world.getBlockAt(x + 3, y - 1, z + 1).setType(Material.PURPUR_BLOCK, false);
            world.getBlockAt(x - 3, y - 1, z - 2).setType(Material.PURPUR_PILLAR, false);
            world.getBlockAt(x + 1, y - 1, z - 4).setType(Material.CALCITE, false);
        }
    }

    /** A watcher marked the way the structure module marks one (PDC watcher + lock_id). */
    static Shulker spawnWatcher(Location base) {
        World world = base.getWorld();
        Location at = new Location(world, base.getBlockX() + 0.5, base.getBlockY(), base.getBlockZ() + 0.5);
        return world.spawn(at, Shulker.class, s -> {
            s.setAttachedFace(BlockFace.DOWN);
            s.setColor(org.bukkit.DyeColor.PURPLE);
            s.setRemoveWhenFarAway(false);
            s.getPersistentDataContainer().set(Keys.WATCHER, PersistentDataType.BYTE, (byte) 1);
            s.getPersistentDataContainer().set(Keys.LOCK_ID, PersistentDataType.STRING, UUID.randomUUID().toString());
            var attr = s.getAttribute(Attribute.MAX_HEALTH);
            if (attr != null) {
                attr.setBaseValue(TEST_HEALTH);
            }
            s.setHealth(TEST_HEALTH);
            s.customName(net.kyori.adventure.text.Component.text("Purpur Watcher"));
        });
    }

}
