package violetarchive.boss;

import com.destroystokyo.paper.entity.ai.VanillaGoal;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.logging.Logger;
import net.kyori.adventure.bossbar.BossBar;
import org.bukkit.Axis;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Barrel;
import org.bukkit.block.Block;
import org.bukkit.block.Chest;
import org.bukkit.block.data.Orientable;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Shulker;
import org.bukkit.entity.ShulkerBullet;
import org.bukkit.entity.Zombie;
import org.bukkit.event.entity.EntityTeleportEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;
import violetarchive.combat.StaggerHub;
import violetarchive.core.Transients;

/**
 * Console selftest for the Watcher on a pad far out in the End (x=6000).
 * {@code start} builds the arena and spawns a marked watcher plus test
 * targets (unaware zombies, a floating armour stand); 30 ticks later the
 * checks run by driving the brain tick by tick; then a short live run on the
 * real timer, a kill, and a final orphan check. {@code report} prints one
 * PASS/FAIL line per check (or PENDING while it runs).
 */
final class WatcherSelfTest {
    private static final int X = 6000;
    private static final int Y = 70;
    private static final int Z = 6000;
    private final WatcherModule module;
    private final List<String> lines = new ArrayList<>();
    private final List<Entity> spawned = new ArrayList<>();
    private final List<Chunk> tickets = new ArrayList<>();
    private World world;
    private Shulker shulker;
    private Encounter enc;
    private Zombie far;
    private Zombie near;
    private ArmorStand raised;
    private Block pillar;
    private Block chest;
    private Block barrel;
    private String pillarData;
    private boolean done;
    private int passed;
    private int failed;

    WatcherSelfTest(WatcherModule module) {
        this.module = module;
    }

    static World endWorld() {
        for (World w : Bukkit.getWorlds()) {
            if (w.getEnvironment() == World.Environment.THE_END) {
                return w;
            }
        }
        return null;
    }

    boolean done() {
        return done;
    }

    List<String> report() {
        List<String> out = new ArrayList<>(lines);
        out.add(done ? "SELFTEST DONE passed=" + passed + " failed=" + failed : "SELFTEST PENDING (" + lines.size() + " checks so far)");
        return out;
    }

    void abort() {
        if (!done) {
            lines.add("FAIL aborted: plugin disabled before the selftest finished");
            finish();
        }
    }

    private void check(String name, boolean ok, String detail) {
        lines.add((ok ? "PASS " : "FAIL ") + name + (detail == null || detail.isEmpty() ? "" : " - " + detail));
        if (ok) {
            passed++;
        } else {
            failed++;
        }
    }

    private void guarded(String name, Runnable body) {
        try {
            body.run();
        } catch (RuntimeException exception) {
            check(name, false, "exception " + exception);
            module.plugin().getLogger().warning("watcher selftest " + name + " threw " + exception);
            exception.printStackTrace();
        }
    }

    // ----------------------------------------------------------------- setup

    String start() {
        world = endWorld();
        if (world == null) {
            check("setup", false, "no End world");
            done = true;
            return "selftest failed: no End world";
        }
        for (int cx = -1; cx <= 1; cx++) {
            for (int cz = -1; cz <= 1; cz++) {
                Chunk c = world.getChunkAt((X >> 4) + cx, (Z >> 4) + cz);
                c.addPluginChunkTicket(module.plugin());
                tickets.add(c);
            }
        }
        Location base = new Location(world, X, Y, Z);
        for (Entity e : world.getNearbyEntities(base, 20, 16, 20)) {
            if (!(e instanceof org.bukkit.entity.Player)) {
                Encounter old = module.encounter(e);
                if (old != null) {
                    module.forget(old, false);
                }
                e.remove();
            }
        }
        BlockJournal.restoreChunk(world.getChunkAt(base), module.plugin().getLogger());
        WatcherDebug.buildPad(base, 7, 8, Material.OBSIDIAN);
        pillar = world.getBlockAt(X + 3, Y - 1, Z);
        Orientable data = (Orientable) Material.PURPUR_PILLAR.createBlockData();
        data.setAxis(Axis.X);
        pillar.setBlockData(data, false);
        pillarData = pillar.getBlockData().getAsString();
        chest = world.getBlockAt(X - 3, Y, Z + 2);
        chest.setType(Material.CHEST, false);
        if (chest.getState() instanceof Chest c) {
            c.getInventory().addItem(new ItemStack(Material.DIAMOND));
        }
        barrel = world.getBlockAt(X - 2, Y - 1, Z - 3);
        barrel.setType(Material.BARREL, false);
        if (barrel.getState() instanceof Barrel b) {
            b.getInventory().addItem(new ItemStack(Material.EMERALD));
        }
        shulker = WatcherDebug.spawnWatcher(base);
        shulker.setPersistent(false);
        spawned.add(shulker);
        far = zombie(new Location(world, X + 0.5, Y, Z - 4.5));
        near = zombie(new Location(world, X - 1.5, Y, Z + 1.5));
        raised = world.spawn(new Location(world, X + 0.5, Y + 1.2, Z + 4.5), ArmorStand.class, a -> {
            a.setGravity(false);
            a.setPersistent(false);
        });
        spawned.add(raised);
        enc = module.register(shulker);
        enc.setAutopilot(false);
        enc.setTestTargets(List.of(far));
        enc.activate();
        module.later(5, () -> guarded("checks", this::runChecks));
        return "selftest started at " + world.getName() + " " + X + " " + Y + " " + Z
                + "; run 'violetarchive watcher selftest-report' after a few seconds of other commands";
    }

    private Zombie zombie(Location at) {
        Zombie z = world.spawn(at, Zombie.class, e -> {
            e.setAware(false);
            e.setSilent(true);
            e.setPersistent(false);
            e.setShouldBurnInDay(false);
            var attr = e.getAttribute(Attribute.MAX_HEALTH);
            if (attr != null) {
                attr.setBaseValue(200);
            }
            e.setHealth(200);
        });
        spawned.add(z);
        return z;
    }

    // ----------------------------------------------------------------- checks

    private boolean drive(int max, BooleanSupplier until) {
        for (int i = 0; i < max; i++) {
            if (until.getAsBoolean()) {
                return true;
            }
            enc.step();
        }
        return until.getAsBoolean();
    }

    private void heal(LivingEntity e) {
        e.setHealth(e.getAttribute(Attribute.MAX_HEALTH).getValue());
        e.setNoDamageTicks(0);
    }

    private boolean pillarRestored() {
        return pillar.getBlockData().getAsString().equals(pillarData) && !BlockJournal.has(pillar);
    }

    private static Logger quiet() {
        Logger logger = Logger.getAnonymousLogger();
        logger.setUseParentHandlers(false);
        return logger;
    }

    private long transientsNearBase() {
        Location base = new Location(world, X, Y, Z);
        return world.getNearbyEntities(base, 24, 16, 24).stream().filter(Transients::isTransient).count();
    }

    private void runChecks() {
        Logger log = module.plugin().getLogger();
        guarded("vanilla-goal-removed", () -> check("vanilla-goal-removed",
                !Bukkit.getMobGoals().hasGoal(shulker, VanillaGoal.SHULKER_ATTACK)
                        && !Bukkit.getMobGoals().hasGoal(shulker, VanillaGoal.SHULKER_PEEK), ""));
        guarded("bullet-cancelled", () -> {
            ShulkerBullet bullet = shulker.launchProjectile(ShulkerBullet.class);
            boolean ok = bullet == null || !bullet.isValid();
            if (bullet != null && bullet.isValid()) {
                bullet.remove();
            }
            check("bullet-cancelled", ok, "");
        });
        guarded("teleport-cancelled", () -> {
            EntityTeleportEvent event = new EntityTeleportEvent(shulker, shulker.getLocation(),
                    shulker.getLocation().add(5, 0, 5));
            Bukkit.getPluginManager().callEvent(event);
            check("teleport-cancelled", event.isCancelled(), "");
        });
        guarded("no-tile-entity-lift", () -> {
            Liftables l = module.liftables();
            boolean config = WatcherConfig.materials(List.of("BARREL", "CHEST", "SAND", "GLASS", "PURPUR_PILLAR"), quiet())
                    .equals(EnumSet.of(Material.PURPUR_PILLAR));
            boolean tileGuard = !new Liftables(EnumSet.of(Material.BARREL)).plain(barrel);
            Block seat = shulker.getLocation().getBlock().getRelative(shulker.getAttachedFace());
            check("no-tile-entity-lift", config && tileGuard && l.canLift(pillar, shulker)
                            && !l.canLift(chest, shulker) && !l.canLift(barrel, shulker) && !l.canLift(seat, shulker),
                    "config=" + config + " tileGuard=" + tileGuard + " pillar=" + l.canLift(pillar, shulker)
                            + " chest=" + l.canLift(chest, shulker) + " barrel=" + l.canLift(barrel, shulker)
                            + " seat=" + l.canLift(seat, shulker));
        });
        guarded("hurl-lifts-whitelisted-block", () -> {
            heal(far);
            boolean started = enc.force(AttackKind.HURL);
            LiftedBlock lb = enc.lifted().isEmpty() ? null : enc.lifted().get(0);
            boolean ok = started && lb != null && lb.hole().equals(pillar) && pillar.getType().isAir()
                    && BlockJournal.has(pillar) && lb.display().isValid() && lb.hitbox().isValid()
                    && Transients.isTransient(lb.display()) && Transients.isTransient(lb.hitbox());
            check("hurl-lifts-whitelisted-block", ok, "started=" + started + " lifted=" + enc.lifted().size()
                    + " hole=" + pillar.getType() + " journal=" + BlockJournal.has(pillar));
        });
        guarded("hurl-hits-and-restores-exact-blockdata", () -> {
            boolean finished = drive(120, () -> enc.lifted().isEmpty());
            double hp = far.getHealth();
            check("hurl-hits-and-restores-exact-blockdata", finished && hp < 200 && pillarRestored(),
                    "target hp " + hp + "/200, block " + pillar.getBlockData().getAsString() + ", state " + enc.state());
        });
        guarded("filled-hole-drops-item", () -> {
            enc.calm();
            boolean started = enc.force(AttackKind.HURL);
            boolean lifted = pillar.getType().isAir() && enc.lifted().size() == 1;
            pillar.setType(Material.STONE, false);
            enc.restoreAll();
            boolean stone = pillar.getType() == Material.STONE;
            List<Item> all = new ArrayList<>(world.getNearbyEntitiesByType(Item.class, pillar.getLocation(), 8));
            List<Item> drops = new ArrayList<>(world.getNearbyEntitiesByType(Item.class,
                    pillar.getLocation().add(0.5, 1, 0.5), 3));
            boolean dropped = drops.stream().anyMatch(i -> i.getItemStack().getType() == Material.PURPUR_PILLAR);
            boolean ok = stone && dropped && !BlockJournal.has(pillar);
            drops.forEach(Entity::remove);
            pillar.setBlockData(Bukkit.createBlockData(pillarData), false);
            enc.calm();
            check("filled-hole-drops-item", ok, "started=" + started + " lifted=" + lifted + " stone=" + stone
                    + " dropped=" + dropped + " items=" + all.size());
        });
        guarded("journal-restores-after-crash", () -> {
            enc.force(AttackKind.HURL);
            enc.abandonLifted();
            boolean journaled = pillar.getType().isAir() && BlockJournal.has(pillar);
            int restored = BlockJournal.restoreChunk(pillar.getChunk(), log);
            enc.calm();
            check("journal-restores-after-crash", journaled && restored >= 1 && pillarRestored(),
                    "journaled=" + journaled + " restored=" + restored);
        });
        guarded("journal-skips-held-blocks", () -> {
            enc.calm();
            enc.force(AttackKind.HURL);
            int restored = BlockJournal.restoreChunk(pillar.getChunk(), log, module::held);
            boolean ok = restored == 0 && pillar.getType().isAir() && BlockJournal.has(pillar);
            enc.calm();
            check("journal-skips-held-blocks", ok && pillarRestored(), "restored=" + restored);
        });
        guarded("shatter-melee", () -> {
            enc.calm();
            double before = enc.poiseFraction();
            enc.force(AttackKind.HURL);
            LiftedBlock lb = enc.lifted().get(0);
            enc.shatter(lb, null);
            enc.step();
            double after = enc.poiseFraction();
            boolean ok = enc.lifted().isEmpty() && pillarRestored()
                    && Math.abs(before - after - module.config().shatterPoise() / module.config().poiseMax()) < 0.02;
            enc.calm();
            check("shatter-melee", ok, String.format("poise %.2f -> %.2f", before, after));
        });
        guarded("shatter-arrow", () -> {
            enc.force(AttackKind.HURL);
            drive(6, () -> false);
            LiftedBlock lb = enc.lifted().isEmpty() ? null : enc.lifted().get(0);
            if (lb == null) {
                check("shatter-arrow", false, "nothing lifted");
                return;
            }
            Vector c = lb.center();
            Arrow arrow = world.spawn(new Location(world, c.getX() + 1.0, c.getY(), c.getZ()), Arrow.class, a -> {
                a.setGravity(false);
                a.setVelocity(new Vector(-1.2, 0, 0));
                a.setPersistent(false);
            });
            enc.step();
            boolean ok = enc.lifted().isEmpty() && pillarRestored();
            arrow.remove();
            enc.calm();
            check("shatter-arrow", ok, "lifted=" + enc.lifted().size());
        });
        guarded("stagger-via-staggerhub", () -> {
            enc.calm();
            boolean registered = StaggerHub.isRegistered(shulker);
            boolean parried = StaggerHub.parried(shulker, null);
            boolean staggered = enc.state() == WatcherState.STAGGER;
            double mult = enc.damageMultiplier();
            int fallen = enc.orbit().fallen();
            float peek = shulker.getPeek();
            boolean recovered = drive(module.config().staggerTicks() + 2, () -> enc.state() == WatcherState.IDLE);
            check("stagger-via-staggerhub", registered && parried && staggered && Math.abs(mult - module.config().staggerMultiplier()) < 1e-6
                            && fallen == 1 && peek > 0.9f && recovered,
                    "registered=" + registered + " staggered=" + staggered + " x" + mult + " fallen=" + fallen
                            + " peek=" + peek + " recovered=" + recovered);
        });
        guarded("slam", () -> {
            enc.calm();
            heal(far);
            heal(near);
            enc.setTestTargets(List.of(far, near));
            enc.force(AttackKind.SLAM);
            boolean marker = enc.marker() != null;
            float peek = shulker.getPeek();
            drive(module.config().slam().windupTicks() - 2, () -> false);
            boolean earlySafe = near.getHealth() >= 200 && enc.state() == WatcherState.WINDUP;
            boolean exposed = drive(10, () -> enc.state() == WatcherState.EXPOSED);
            boolean ok = marker && peek < 0.01f && earlySafe && exposed && near.getHealth() < 200 && far.getHealth() >= 200
                    && enc.marker() == null && Math.abs(enc.damageMultiplier() - module.config().exposedMultiplier()) < 1e-6;
            check("slam", ok, "marker=" + marker + " peek=" + peek + " earlySafe=" + earlySafe + " exposed=" + exposed
                    + " near=" + near.getHealth() + " far=" + far.getHealth());
            enc.calm();
        });
        guarded("phase-two-at-half", () -> {
            enc.setTestTargets(List.of(far));
            double max = shulker.getAttribute(Attribute.MAX_HEALTH).getValue();
            shulker.setHealth(max * module.config().phaseTwoFraction() - 1);
            enc.step();
            boolean shifting = enc.state() == WatcherState.PHASE_SHIFT;
            double hp = shulker.getHealth();
            shulker.damage(5);
            boolean invulnerable = Math.abs(shulker.getHealth() - hp) < 1e-6;
            boolean pink = enc.bar().bar().color() == BossBar.Color.PINK;
            boolean finished = drive(module.config().phaseShiftTicks() + 2, () -> enc.state() == WatcherState.IDLE);
            check("phase-two-at-half", shifting && invulnerable && pink && finished && enc.phase() == 2,
                    "shifting=" + shifting + " invulnerable=" + invulnerable + " pink=" + pink + " phase=" + enc.phase());
        });
        guarded("prism-wave-jump-over", () -> {
            heal(far);
            double standHp = raised.getHealth();
            boolean grounded = far.isOnGround();
            enc.setTestTargets(List.of(far, raised));
            enc.force(AttackKind.WAVE);
            boolean done = drive(200, () -> enc.state() == WatcherState.RECOVERY);
            boolean ok = done && grounded && far.getHealth() < 200 && raised.getHealth() >= standHp;
            check("prism-wave-jump-over", ok, "grounded=" + grounded + " far=" + far.getHealth()
                    + " raised=" + raised.getHealth() + "/" + standHp);
            enc.calm();
        });
        guarded("phase-two-volley", () -> {
            Block a = world.getBlockAt(X - 4, Y - 1, Z - 1);
            Block b = world.getBlockAt(X + 2, Y - 1, Z + 3);
            a.setType(Material.END_STONE, false);
            b.setType(Material.CALCITE, false);
            heal(far);
            enc.setTestTargets(List.of(far));
            enc.force(AttackKind.HURL);
            List<Long> releases = enc.lifted().stream().map(LiftedBlock::releaseAt).sorted().toList();
            int count = releases.size();
            boolean staggered = count == 3 && releases.get(1) - releases.get(0) == module.config().hurl().volleyGapTicks()
                    && releases.get(2) - releases.get(1) == module.config().hurl().volleyGapTicks();
            boolean finished = drive(200, () -> enc.lifted().isEmpty());
            boolean restored = a.getType() == Material.END_STONE && b.getType() == Material.CALCITE && pillarRestored();
            enc.calm();
            a.setType(Material.OBSIDIAN, false);
            b.setType(Material.OBSIDIAN, false);
            check("phase-two-volley", enc.phase() == 2 && staggered && finished && restored,
                    "blocks=" + count + " releases=" + releases + " restored=" + restored + " far=" + far.getHealth());
        });
        guarded("leash-reset", () -> {
            enc.force(AttackKind.HURL);
            enc.setTestTargets(List.of());
            boolean slept = drive(module.config().leashTicks() + 10, () -> !enc.active());
            double max = shulker.getAttribute(Attribute.MAX_HEALTH).getValue();
            boolean ok = slept && enc.lifted().isEmpty() && pillarRestored() && shulker.getHealth() >= max - 0.01
                    && enc.phase() == 1 && enc.bar().bar().color() == BossBar.Color.PURPLE && enc.orbit().fallen() == 0;
            check("leash-reset", ok, "dormant=" + slept + " hp=" + shulker.getHealth() + " phase=" + enc.phase()
                    + " lifted=" + enc.lifted().size());
        });
        guarded("no-orphan-transients-when-idle", () -> {
            long left = transientsNearBase();
            check("no-orphan-transients-when-idle", left == 0, left + " tagged entities left");
        });
        guarded("chest-and-barrel-untouched", () -> {
            boolean ok = chest.getState() instanceof Chest c && c.getInventory().contains(Material.DIAMOND)
                    && barrel.getState() instanceof Barrel b && b.getInventory().contains(Material.EMERALD);
            check("chest-and-barrel-untouched", ok, "");
        });
        // Live part: let the real shared timer run the brain for a while.
        heal(far);
        enc.setTestTargets(List.of(far));
        enc.setAutopilot(true);
        enc.activate();
        enc.calm();
        enc.skipRest();
        int before = enc.history().size();
        module.later(6, () -> guarded("live-ticker-attacks", () -> {
            check("live-ticker-attacks", enc.history().size() > before, "attacks " + enc.history().subList(before,
                    enc.history().size()) + " state " + enc.state());
            shulker.setHealth(0);
            module.later(12, () -> guarded("death-cleanup", this::afterDeath));
        }));
    }

    private void afterDeath() {
        long left = transientsNearBase();
        boolean ok = module.encounter(shulker) == null && !StaggerHub.isRegistered(shulker) && left == 0
                && pillarRestored() && BlockJournal.size(pillar.getChunk()) == 0;
        check("death-cleanup", ok, "transients=" + left + " registered=" + StaggerHub.isRegistered(shulker)
                + " journal=" + BlockJournal.size(pillar.getChunk()));
        finish();
    }

    private void finish() {
        for (Entity e : spawned) {
            if (e.isValid()) {
                e.remove();
            }
        }
        if (world != null) {
            for (Item item : world.getNearbyEntitiesByType(Item.class, new Location(world, X, Y, Z), 20)) {
                item.remove();
            }
        }
        for (Chunk c : tickets) {
            c.removePluginChunkTicket(module.plugin());
        }
        done = true;
    }
}
