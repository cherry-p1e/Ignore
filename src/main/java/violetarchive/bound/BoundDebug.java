package violetarchive.bound;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import java.util.UUID;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Evoker;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Zombie;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Vector;
import violetarchive.debug.DebugRoot;

/**
 * {@code /violetarchive bound ...}: admin tools. Player forms act in front of
 * the admin; console forms use a small pad far out in the End
 * (x = {@value BoundSelfTest#CONSOLE_X}).
 */
final class BoundDebug {
    private BoundDebug() {
    }

    static void register(LiteralArgumentBuilder<CommandSourceStack> node, BoundModule module) {
        node.executes(ctx -> reply(ctx.getSource(),
                        "spawn custodian|scribe|group, inspect, trigger <bash|sweep|cleave|bolt|binding|summon>, "
                                + "selftest, selftest-report"))
                .then(Commands.literal("spawn")
                        .then(Commands.literal("custodian").executes(ctx -> spawn(ctx.getSource(), module, "custodian")))
                        .then(Commands.literal("scribe").executes(ctx -> spawn(ctx.getSource(), module, "scribe")))
                        .then(Commands.literal("group").executes(ctx -> spawn(ctx.getSource(), module, "group"))))
                .then(Commands.literal("inspect").executes(ctx -> inspect(ctx.getSource(), module)))
                .then(trigger(module))
                .then(Commands.literal("selftest").executes(ctx -> {
                    guarded(ctx.getSource(), module, sender -> BoundSelfTest.run(module, sender));
                    return 1;
                }))
                .then(Commands.literal("selftest-report").executes(ctx -> {
                    guarded(ctx.getSource(), module, sender -> BoundSelfTest.report(module, sender));
                    return 1;
                }));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> trigger(BoundModule module) {
        LiteralArgumentBuilder<CommandSourceStack> node = Commands.literal("trigger");
        for (CustodianAttack attack : CustodianAttack.values()) {
            node.then(Commands.literal(attack.name().toLowerCase()).executes(ctx -> {
                guarded(ctx.getSource(), module, sender -> trigger(sender, module, attack, null));
                return 1;
            }));
        }
        for (ScribeAttack attack : ScribeAttack.values()) {
            node.then(Commands.literal(attack.name().toLowerCase()).executes(ctx -> {
                guarded(ctx.getSource(), module, sender -> trigger(sender, module, null, attack));
                return 1;
            }));
        }
        return node;
    }

    private static int reply(CommandSourceStack source, String text) {
        DebugRoot.say(source.getSender(), text);
        return 1;
    }

    private static void guarded(CommandSourceStack source, BoundModule module, Consumer<CommandSender> action) {
        CommandSender sender = source.getSender();
        if (!module.enabled()) {
            DebugRoot.say(sender, "bound module is not enabled");
            return;
        }
        try {
            action.accept(sender);
        } catch (RuntimeException exception) {
            DebugRoot.say(sender, "FAIL exception " + exception);
            module.plugin().getLogger().warning("violetarchive bound debug failed: " + exception);
        }
    }

    // ---- spawn ----

    /** Ground spot about four blocks in front of a player, or the console pad. */
    private static Location spot(CommandSender sender, BoundModule module) {
        if (sender instanceof Player player) {
            Vector dir = player.getLocation().getDirection().setY(0);
            if (dir.lengthSquared() < 1.0E-4) {
                dir = new Vector(0, 0, 1);
            }
            Location at = player.getLocation().add(dir.normalize().multiply(4));
            Block ground = at.getBlock();
            for (int i = 0; i < 4 && ground.isPassable() && ground.getY() > at.getWorld().getMinHeight(); i++) {
                ground = ground.getRelative(BlockFace.DOWN);
            }
            Location out = ground.getLocation().add(0.5, 1, 0.5);
            out.setYaw(player.getLocation().getYaw() + 180);
            return out;
        }
        return BoundSelfTest.consolePad(module);
    }

    private static int spawn(CommandSourceStack source, BoundModule module, String what) {
        guarded(source, module, sender -> {
            Location at = spot(sender, module);
            if (at == null) {
                DebugRoot.say(sender, "no End world for the console pad");
                return;
            }
            BoundService service = module.service();
            if ("group".equals(what)) {
                String group = "debug-" + UUID.randomUUID().toString().substring(0, 6);
                Vector back = CustodianBrain.forward(at.getYaw()).multiply(-1);
                Vector side = new Vector(-back.getZ(), 0, back.getX());
                BoundBrain a = spawnMarked(service, at.clone().add(side.clone().multiply(1.5)), "custodian", group);
                BoundBrain b = spawnMarked(service, at.clone().add(side.clone().multiply(-1.5)), "custodian", group);
                BoundBrain c = spawnMarked(service, at.clone().add(back.clone().multiply(6)), "scribe", group);
                DebugRoot.say(sender, "group " + group + ": " + (a != null) + " " + (b != null) + " " + (c != null)
                        + " at " + BoundBrain.pos(at));
                return;
            }
            BoundBrain brain = spawnMarked(service, at, what, null);
            DebugRoot.say(sender, brain == null ? "spawn refused (peaceful or another plugin)"
                    : what + " " + brain.mob().getUniqueId().toString().substring(0, 8) + " at " + BoundBrain.pos(at));
        });
        return 1;
    }

    /** Spawns a mob carrying the spawn contract, exactly as a building template would. */
    static BoundBrain spawnMarked(BoundService service, Location at, String kind, String group) {
        Class<? extends Mob> type = BoundKeys.CUSTODIAN.equals(kind) ? Zombie.class : Evoker.class;
        Mob mob = at.getWorld().spawn(at, type, m -> {
            m.getPersistentDataContainer().set(BoundKeys.ENEMY, PersistentDataType.STRING, kind);
            if (group != null) {
                m.getPersistentDataContainer().set(BoundKeys.GROUP, PersistentDataType.STRING, group);
            }
        });
        if (!mob.isValid()) {
            return null;
        }
        // spawn() sets only the entity yaw; without this the body starts at 0 and the head and
        // body then settle somewhere in between, so the mob would not face where it was placed
        BoundBrain.turn(mob, at.getYaw());
        return service.ensure(mob);
    }

    // ---- inspect / trigger ----

    static BoundBrain nearest(BoundService service, CommandSender sender) {
        Location from = sender instanceof Player p ? p.getLocation() : null;
        BoundBrain best = null;
        double bestDist = Double.MAX_VALUE;
        for (BoundBrain brain : service.brains()) {
            if (from == null) {
                return brain;
            }
            if (brain.mob().getWorld() != from.getWorld()) {
                continue;
            }
            double d = brain.mob().getLocation().distanceSquared(from);
            if (d < bestDist && d <= 64 * 64) {
                bestDist = d;
                best = brain;
            }
        }
        return best;
    }

    private static int inspect(CommandSourceStack source, BoundModule module) {
        guarded(source, module, sender -> {
            BoundService service = module.service();
            DebugRoot.say(sender, "live bound " + service.brains().size() + ", pages " + service.pages().size()
                    + ", ink bolts " + service.bolts().size());
            BoundBrain brain = nearest(service, sender);
            DebugRoot.say(sender, brain == null ? "no Bound nearby" : brain.describe(Bukkit.getCurrentTick()));
        });
        return 1;
    }

    private static void trigger(CommandSender sender, BoundModule module, CustodianAttack melee, ScribeAttack spell) {
        BoundService service = module.service();
        BoundBrain brain = null;
        Location from = sender instanceof Player p ? p.getLocation() : null;
        double bestDist = Double.MAX_VALUE;
        for (BoundBrain b : service.brains()) {
            boolean fits = melee != null ? b instanceof CustodianBrain : b instanceof ScribeBrain;
            if (!fits) {
                continue;
            }
            if (from == null) {
                brain = b;
                break;
            }
            if (b.mob().getWorld() != from.getWorld()) {
                continue;
            }
            double d = b.mob().getLocation().distanceSquared(from);
            if (d < bestDist) {
                bestDist = d;
                brain = b;
            }
        }
        if (brain == null) {
            DebugRoot.say(sender, "no " + (melee != null ? "Custodian" : "Scribe") + " loaded");
            return;
        }
        if (sender instanceof Player player && brain.currentTarget() == null && BoundBrain.eligible(player)) {
            brain.mob().setTarget(player);
        }
        if (brain instanceof CustodianBrain c) {
            c.forceAttack(melee);
        } else if (brain instanceof ScribeBrain s) {
            s.forceAttack(spell);
        }
        DebugRoot.say(sender, "queued " + (melee != null ? melee : spell) + " on " + brain.describe(Bukkit.getCurrentTick()));
    }
}
