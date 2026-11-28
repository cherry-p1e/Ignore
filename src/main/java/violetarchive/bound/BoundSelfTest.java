package violetarchive.bound;

import com.destroystokyo.paper.entity.ai.Goal;
import com.destroystokyo.paper.entity.ai.VanillaGoal;
import io.papermc.paper.event.entity.EntityKnockbackEvent;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import org.bukkit.Bukkit;
import org.bukkit.DyeColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Evoker;
import org.bukkit.entity.Item;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Vex;
import org.bukkit.entity.Zombie;
import org.bukkit.event.entity.EntityTransformEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ArmorMeta;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.inventory.meta.ShieldMeta;
import org.bukkit.inventory.meta.trim.TrimMaterial;
import org.bukkit.inventory.meta.trim.TrimPattern;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;
import violetarchive.combat.StaggerHub;
import violetarchive.core.Transients;
import violetarchive.debug.DebugRoot;

/**
 * Console self test on a pad far out in the End (x = {@value #X}). Game ticks
 * do not advance during an RCON burst and a chunk without players never
 * ticks its entities, so every brain is driven here by direct calls with a
 * simulated clock, against unaware Zombies as targets. The pad's blocks are
 * restored afterwards and leftovers are checked; {@link #report} repeats the
 * result and re-checks cleanup later.
 */
final class BoundSelfTest {
    static final int X = 9016;
    static final int Y = 120;
    static final int Z = 8;
    static final int CONSOLE_X = 9040;
    private static final int PAD = 7;

    private static final List<String> LAST = new ArrayList<>();
    private static final Set<UUID> SPAWNED = new HashSet<>();

    private final BoundModule module;
    private final BoundService service;
    private final List<String> lines = new ArrayList<>();
    private World end;
    private long sim;
    private int pass;
    private int fail;

    private BoundSelfTest(BoundModule module) {
        this.module = module;
        this.service = module.service();
    }

    private void check(String name, boolean ok, String detail) {
        if (ok) {
            pass++;
            lines.add("PASS " + name);
        } else {
            fail++;
            lines.add("FAIL " + name + (detail == null || detail.isEmpty() ? "" : ": " + detail));
        }
    }

    static World endWorld() {
        for (World world : Bukkit.getWorlds()) {
            if (world.getEnvironment() == World.Environment.THE_END) {
                return world;
            }
        }
        return null;
    }

    /** Console spawn spot: a 5x5 end-stone pad away from the self-test pad (built if missing). */
    static Location consolePad(BoundModule module) {
        World w = endWorld();
        if (w == null) {
            return null;
        }
        w.getChunkAt(CONSOLE_X >> 4, Z >> 4);
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                Block b = w.getBlockAt(CONSOLE_X + dx, Y - 1, Z + dz);
                if (b.getType().isAir()) {
                    b.setType(Material.END_STONE, false);
                }
            }
        }
        return new Location(w, CONSOLE_X + 0.5, Y, Z + 0.5);
    }

    static void abort(BoundModule module) {
        if (module.service() != null) {
            module.service().useClock(null);
        }
    }

    static void run(BoundModule module, CommandSender sender) {
        BoundSelfTest test = new BoundSelfTest(module);
        test.execute();
        LAST.clear();
        LAST.addAll(test.lines);
        LAST.add("RESULT " + (test.fail == 0 ? "PASS" : "FAIL") + " " + test.pass + " passed, " + test.fail + " failed");
        for (String line : LAST) {
            DebugRoot.say(sender, line);
        }
    }

    static void report(BoundModule module, CommandSender sender) {
        if (LAST.isEmpty()) {
            DebugRoot.say(sender, "no selftest has run");
            return;
        }
        BoundSelfTest late = new BoundSelfTest(module);
        late.end = endWorld();
        if (late.end != null) {
            late.cleanupChecks("later");
        }
        for (String line : LAST) {
            DebugRoot.say(sender, line);
        }
        for (String line : late.lines) {
            DebugRoot.say(sender, line);
        }
    }

    // ---- driver ----

    private void execute() {
        end = endWorld();
        if (end == null) {
            check("end world", false, "no End world loaded");
            return;
        }
        SPAWNED.clear();
        int cx = X >> 4;
        int cz = Z >> 4;
        boolean wasForced = end.isChunkForceLoaded(cx, cz);
        end.getChunkAt(cx, cz);
        end.setChunkForceLoaded(cx, cz, true);
        end.addPluginChunkTicket(cx, cz, module.plugin());
        List<BlockData> blocks = new ArrayList<>();
        snapshot(blocks);
        sim = Bukkit.getCurrentTick() + 1000;
        service.useClock(sim);
        try {
            buildPad();
            section("dressing", this::dressing);
            section("guard", this::guard);
            section("cleave", this::cleave);
            section("sweep", this::sweep);
            section("tokens", this::tokens);
            section("stagger", this::stagger);
            section("rage", this::rage);
            section("escort", this::escort);
            section("ink bolt", this::inkBolt);
            section("binding", this::binding);
            section("pages", this::pages);
            section("leash", this::leash);
        } finally {
            service.useClock(null);
            removeSpawned();
            restore(blocks);
            cleanupChecks("now");
            if (!wasForced) {
                end.setChunkForceLoaded(cx, cz, false);
            }
            end.removePluginChunkTicket(cx, cz, module.plugin());
        }
    }

    private void section(String name, Runnable body) {
        try {
            body.run();
        } catch (RuntimeException exception) {
            check(name + " ran", false, "exception " + exception);
            module.plugin().getLogger().warning("bound selftest " + name + " threw " + exception);
            exception.printStackTrace();
        } finally {
            removeSpawned();
        }
    }

    /** Advance the simulated clock by one tick and step the brain. */
    private void tick(BoundBrain brain) {
        sim++;
        service.useClock(sim);
        brain.step(sim);
    }

    private boolean drive(BoundBrain brain, int max, BooleanSupplier until) {
        for (int i = 0; i < max; i++) {
            if (until.getAsBoolean()) {
                return true;
            }
            tick(brain);
        }
        return until.getAsBoolean();
    }

    private Location at(double dx, double dz) {
        return new Location(end, X + 0.5 + dx, Y, Z + 0.5 + dz);
    }

    private Location facing(double dx, double dz, float yaw) {
        Location l = at(dx, dz);
        l.setYaw(yaw);
        return l;
    }

    private CustodianBrain custodian(double dx, double dz, float yaw) {
        BoundBrain b = BoundDebug.spawnMarked(service, facing(dx, dz, yaw), BoundKeys.CUSTODIAN, null);
        if (b == null) {
            throw new IllegalStateException("custodian spawn refused (difficulty " + end.getDifficulty() + ")");
        }
        SPAWNED.add(b.mob().getUniqueId());
        b.mob().setRotation(yaw, 0);
        return (CustodianBrain) b;
    }

    private ScribeBrain scribe(double dx, double dz, float yaw) {
        BoundBrain b = BoundDebug.spawnMarked(service, facing(dx, dz, yaw), BoundKeys.SCRIBE, null);
        if (b == null) {
            throw new IllegalStateException("scribe spawn refused (difficulty " + end.getDifficulty() + ")");
        }
        SPAWNED.add(b.mob().getUniqueId());
        b.mob().setRotation(yaw, 0);
        return (ScribeBrain) b;
    }

    /** An unaware zombie: a stand-in target that never moves or fights back. */
    private Zombie dummy(double dx, double dz) {
        Zombie z = end.spawn(at(dx, dz), Zombie.class, e -> {
            e.setAware(false);
            e.setSilent(true);
            e.setPersistent(false);
            e.setShouldBurnInDay(false);
            e.setAdult();
            e.getEquipment().clear();
            Dresser.base(e, Attribute.SPAWN_REINFORCEMENTS, 0);
            Dresser.base(e, Attribute.MAX_HEALTH, 200);
            e.setHealth(200);
        });
        SPAWNED.add(z.getUniqueId());
        return z;
    }

    private static void moveTo(LivingEntity e, Location l) {
        e.teleport(l);
        e.setVelocity(new Vector());
    }

    // ---- dressing ----

    private void dressing() {
        CustodianBrain c = custodian(-3, 0, 0);
        Zombie z = (Zombie) c.mob();
        var pdc = z.getPersistentDataContainer();
        check("custodian dressed from PDC contract on add", service.brain(z) == c
                && pdc.has(BoundKeys.DRESSED, PersistentDataType.BYTE), "");
        EntityEquipment eq = z.getEquipment();
        ItemStack chest = eq.getChestplate();
        boolean livery = chest != null && chest.getType() == Material.LEATHER_CHESTPLATE
                && chest.getItemMeta() instanceof LeatherArmorMeta lm && lm.getColor().equals(Dresser.VIOLET_CLOTH)
                && chest.getItemMeta() instanceof ArmorMeta am && am.hasTrim()
                && am.getTrim().getMaterial().equals(TrimMaterial.AMETHYST)
                && am.getTrim().getPattern().equals(TrimPattern.SENTRY);
        boolean shield = eq.getItemInOffHand().getType() == Material.SHIELD
                && eq.getItemInOffHand().getItemMeta() instanceof ShieldMeta sm && sm.getBaseColor() == DyeColor.PURPLE
                && !sm.getPatterns().isEmpty();
        check("custodian equipment (violet trimmed leather, banner shield, iron axe)", livery && shield
                && eq.getItemInMainHand().getType() == Material.IRON_AXE
                && eq.getHelmet() != null && eq.getBoots() != null, "chest " + chest + " off " + eq.getItemInOffHand());
        boolean zeroDrops = true;
        for (EquipmentSlot slot : new EquipmentSlot[] {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS,
                EquipmentSlot.FEET, EquipmentSlot.HAND, EquipmentSlot.OFF_HAND}) {
            zeroDrops &= eq.getDropChance(slot) == 0f;
        }
        check("equipment drop chances 0", zeroDrops, "");
        AttributeInstance max = z.getAttribute(Attribute.MAX_HEALTH);
        AttributeInstance scale = z.getAttribute(Attribute.SCALE);
        AttributeInstance reinf = z.getAttribute(Attribute.SPAWN_REINFORCEMENTS);
        check("custodian attributes (40 HP, scale 1.1, no reinforcements)", max != null
                && Math.abs(max.getValue() - service.tuning().custodian().health()) < 0.01
                && Math.abs(z.getHealth() - max.getValue()) < 0.01
                && scale != null && Math.abs(scale.getBaseValue() - service.tuning().custodian().scale()) < 0.001
                && reinf != null && reinf.getValue() == 0, "hp " + z.getHealth() + " scale "
                + (scale == null ? "-" : scale.getBaseValue()));
        check("custodian no burn, no pickup, adult, no door breaking", !z.shouldBurnInDay() && !z.getCanPickupItems()
                && z.isAdult() && !z.canBreakDoors() && !z.isInsideVehicle(), "");
        check("never despawns (persistent, not removed when far)", z.isPersistent() && !z.getRemoveWhenFarAway(), "");
        int[] home = pdc.get(BoundKeys.HOME, PersistentDataType.INTEGER_ARRAY);
        Location spawn = at(-3, 0);
        check("home set on first dress", home != null && home.length == 3 && home[0] == spawn.getBlockX()
                && home[1] == spawn.getBlockY() && home[2] == spawn.getBlockZ(), "");
        var goals = Bukkit.getMobGoals();
        check("zombie vanilla goals removed", !goals.hasGoal(z, VanillaGoal.ZOMBIE_ATTACK)
                && !goals.hasGoal(z, VanillaGoal.ZOMBIE_ATTACK_TURTLE_EGG)
                && !goals.hasGoal(z, VanillaGoal.ZOMBIE_ATTACK_VILLAGER)
                && !goals.hasGoal(z, VanillaGoal.NEAREST_ATTACKABLE)
                && !goals.hasGoal(z, VanillaGoal.BREAK_DOOR)
                && foreignGoals(z) == 0, "foreign " + goalKeys(z));
        check("custodian brain installed once", goals.getGoals((Mob) z, BoundBrain.KEY).size() == 1, "");
        EntityTransformEvent drown = new EntityTransformEvent(z, List.of(z), EntityTransformEvent.TransformReason.DROWNED);
        Bukkit.getPluginManager().callEvent(drown);
        check("drowned conversion cancelled", drown.isCancelled(), "");

        z.setHealth(31);
        int live = service.brains().size();
        service.dress(z);
        service.dress(z);
        check("re-dress is idempotent", goals.getGoals((Mob) z, BoundBrain.KEY).size() == 1
                && Math.abs(z.getHealth() - 31) < 0.01 && max != null && Math.abs(max.getValue() - 40) < 0.01
                && z.getEquipment().getItemInMainHand().getType() == Material.IRON_AXE
                && service.brains().size() == live && StaggerHub.isRegistered(z),
                "goals " + goals.getGoals((Mob) z, BoundBrain.KEY).size() + " hp " + z.getHealth());

        ScribeBrain s = scribe(3, 0, 90);
        Evoker e = s.evoker();
        check("scribe dressed from PDC contract on add", service.brain(e) == s
                && e.getPersistentDataContainer().has(BoundKeys.DRESSED, PersistentDataType.BYTE)
                && e.getEquipment().getItemInMainHand().getType() == Material.BOOK
                && Math.abs(e.getHealth() - service.tuning().scribe().health()) < 0.01, "hp " + e.getHealth());
        check("evoker spells removed (fangs, vex, wololo)", !goals.hasGoal(e, VanillaGoal.EVOKER_ATTACK_SPELL)
                && !goals.hasGoal(e, VanillaGoal.EVOKER_SUMMON_SPELL)
                && !goals.hasGoal(e, VanillaGoal.EVOKER_WOLOLO_SPELL)
                && !goals.hasGoal(e, VanillaGoal.EVOKER_CASTING_SPELL)
                && foreignGoals(e) == 0, "foreign " + goalKeys(e));
        check("bound in stagger hub", StaggerHub.isRegistered(z) && StaggerHub.isRegistered(e), "");

        Zombie plain = dummy(0, 4);
        check("unmarked zombie stays vanilla", service.brain(plain) == null, "");
    }

    private static int foreignGoals(Mob mob) {
        int n = 0;
        for (Goal<Mob> g : Bukkit.getMobGoals().getAllGoals(mob)) {
            String key = g.getKey().getNamespacedKey().getKey();
            if (!g.getKey().equals(BoundBrain.KEY) && !"has_rider".equals(key)) {
                n++;
            }
        }
        return n;
    }

    private static String goalKeys(Mob mob) {
        StringBuilder sb = new StringBuilder();
        for (Goal<Mob> g : Bukkit.getMobGoals().getAllGoals(mob)) {
            sb.append(g.getKey().getNamespacedKey().getKey()).append(' ');
        }
        return sb.toString();
    }

    // ---- custodian ----

    private void guard() {
        CustodianBrain c = custodian(0, 0, 0);
        Zombie z = (Zombie) c.mob();
        Zombie front = dummy(0, 2);
        Zombie back = dummy(0, -2);
        check("guard up while idle", c.guarding(), "state " + c.state());
        double hp = z.getHealth();
        double poise = c.poise().fraction();
        z.setNoDamageTicks(0);
        z.damage(4, front);
        check("guard blocks frontal hit", Math.abs(z.getHealth() - hp) < 0.001, "lost " + (hp - z.getHealth()));
        double expected = poise - service.tuning().custodian().guardPoise() / service.tuning().custodian().poise();
        check("guarded hit costs 5 poise", Math.abs(c.poise().fraction() - expected) < 0.01,
                "poise " + c.poise().fraction() + " expected " + expected);
        moveTo(z, facing(0, 0, 0));
        z.setRotation(0, 0);
        z.setNoDamageTicks(0);
        z.damage(4, back);
        check("guard does not cover the back", z.getHealth() < hp - 0.5, "lost " + (hp - z.getHealth()));
        check("guard arc is 100 degrees", GuardArc.covers(0, 1, 1.2, 100) && !GuardArc.covers(0, 1, 0.5, 100), "");
    }

    private void cleave() {
        CustodianBrain c = custodian(0, 0, 0);
        Zombie z = (Zombie) c.mob();
        Zombie target = dummy(0, 2.2);
        c.forceTarget(target);
        c.forceAttack(CustodianAttack.CLEAVE);
        tick(c);
        check("cleave wind-up starts with a token, shield lowered", c.state() == CustodianBrain.State.WINDUP
                && c.current() == CustodianAttack.CLEAVE && c.shieldLowered()
                && z.getEquipment().getItemInOffHand().getType().isAir()
                && service.melee().holds(z.getUniqueId()), "state " + c.state() + " current " + c.current());
        check("guard down during the attack", !c.guarding(), "");
        check("super armour during cleave wind-up", c.superArmour(), "");
        EntityKnockbackEvent kb = new EntityKnockbackEvent(z, EntityKnockbackEvent.Cause.ENTITY_ATTACK, new Vector(1, 0, 0));
        Bukkit.getPluginManager().callEvent(kb);
        check("knockback cancelled during cleave", kb.isCancelled(), "");

        int windup = service.tuning().custodian().cleaveWindup();
        int lockAt = windup - service.tuning().custodian().cleaveLock();
        for (int i = 1; i < 5; i++) {
            tick(c);
        }
        moveTo(target, at(2.2, 0));
        tick(c);
        check("facing tracks the target before the lock", GuardArc.yawDelta(z.getLocation().getYaw(), -90) < 2,
                "yaw " + z.getLocation().getYaw());
        moveTo(target, at(0, 2.2));
        drive(c, 40, () -> !Float.isNaN(c.lockedYaw()));
        check("facing locks " + service.tuning().custodian().cleaveLock() + "t before the hit",
                GuardArc.yawDelta(c.lockedYaw(), 0) < 2 && c.state() == CustodianBrain.State.WINDUP,
                "locked " + c.lockedYaw() + " state " + c.state());
        moveTo(target, at(2.2, 0));
        double hp = target.getHealth();
        boolean turned = false;
        for (int i = lockAt + 1; i < windup; i++) {
            tick(c);
            turned |= GuardArc.yawDelta(z.getLocation().getYaw(), 0) > 1;
        }
        check("no turning after the lock", !turned && c.state() == CustodianBrain.State.WINDUP,
                "yaw " + z.getLocation().getYaw() + " state " + c.state());
        tick(c);
        check("active frame after " + windup + "t wind-up", c.state() == CustodianBrain.State.ACTIVE, "state " + c.state());
        check("stepping aside dodges the cleave", Math.abs(target.getHealth() - hp) < 0.001, "");
        drive(c, 10, () -> c.state() != CustodianBrain.State.ACTIVE);
        check("cleave recovery is the punish window (guard down, token freed)",
                c.state() == CustodianBrain.State.RECOVERY && !c.guarding() && !service.melee().holds(z.getUniqueId()),
                "state " + c.state());
        int recovery = 0;
        while (c.state() == CustodianBrain.State.RECOVERY && recovery < 200) {
            tick(c);
            recovery++;
        }
        check("recovery lasts " + service.tuning().custodian().cleaveRecovery() + "t, shield restored",
                Math.abs(recovery - service.tuning().custodian().cleaveRecovery()) <= 1 && !c.shieldLowered()
                        && z.getEquipment().getItemInOffHand().getType() == Material.SHIELD, "recovery " + recovery);

        moveTo(target, at(0, 2.2));
        target.setNoDamageTicks(0);
        hp = target.getHealth();
        c.forceAttack(CustodianAttack.CLEAVE);
        drive(c, 80, () -> c.state() == CustodianBrain.State.RECOVERY);
        check("cleave lands along its line", target.getHealth() < hp - 5, "lost " + (hp - target.getHealth()));
        check("cleave is unblockable and breaks a raised shield", !CustodianAttack.CLEAVE.blockable()
                && ShieldRule.outcome(false, true, true) == ShieldRule.Outcome.BROKEN
                && ShieldRule.outcome(true, true, true) == ShieldRule.Outcome.BLOCKED, "");
    }

    private void sweep() {
        CustodianBrain c = custodian(0, 0, 0);
        Zombie side = dummy(1.6, 1.6);
        c.forceTarget(side);
        c.forceAttack(CustodianAttack.SWEEP);
        double hp = side.getHealth();
        tick(c);
        boolean ok = c.current() == CustodianAttack.SWEEP;
        drive(c, 60, () -> c.state() == CustodianBrain.State.RECOVERY);
        check("sweep (120 degree arc) hits a target at the side", ok && side.getHealth() < hp - 1,
                "lost " + (hp - side.getHealth()) + " state " + c.state());
        check("picker answers circling with the sweep", c.picker().pick(2, 10, true, false, List.of(), 0.1)
                == CustodianAttack.SWEEP, "");
    }

    private void tokens() {
        Zombie target = dummy(0, 0);
        List<CustodianBrain> group = List.of(custodian(-2, -1, -60), custodian(2, -1, 60), custodian(0, 2.2, 180));
        for (CustodianBrain c : group) {
            c.forceTarget(target);
        }
        int maxHolders = 0;
        long firstGrant = -1;
        long secondGrant = -1;
        int before = 0;
        for (int i = 0; i < 40; i++) {
            sim++;
            service.useClock(sim);
            for (CustodianBrain c : group) {
                c.step(sim);
            }
            int holders = service.melee().holderCount(target.getUniqueId());
            maxHolders = Math.max(maxHolders, holders);
            int windups = group.stream().mapToInt(c -> c.windups).sum();
            if (windups > before) {
                if (firstGrant < 0) {
                    firstGrant = sim;
                } else if (secondGrant < 0) {
                    secondGrant = sim;
                }
                before = windups;
            }
        }
        check("at most 2 melee attackers per target", maxHolders <= 2 && maxHolders >= 1, "max " + maxHolders);
        check(">= 10t between telegraphs", firstGrant > 0 && (secondGrant < 0
                        || secondGrant - firstGrant >= service.tuning().telegraphGapTicks()),
                "first " + firstGrant + " second " + secondGrant);
    }

    private void stagger() {
        CustodianBrain c = custodian(0, 0, 180);
        Zombie z = (Zombie) c.mob();
        Zombie back = dummy(0, 2);
        z.setNoDamageTicks(0);
        double hp = z.getHealth();
        z.damage(3, back);
        double normal = hp - z.getHealth();
        check("stagger hub registered", StaggerHub.isRegistered(z), "");
        StaggerHub.parried(z, null);
        check("parry via StaggerHub staggers (guard down)", c.state() == CustodianBrain.State.STAGGER && !c.guarding(),
                "state " + c.state());
        moveTo(z, facing(0, 0, 180));
        z.setRotation(180, 0);
        z.setNoDamageTicks(0);
        hp = z.getHealth();
        z.damage(3, back);
        double staggered = hp - z.getHealth();
        double ratio = normal > 0 ? staggered / normal : 0;
        check("staggered takes x1.5 damage", ratio > 1.35 && ratio < 1.75, "normal " + normal + " staggered " + staggered);
        int ticks = 0;
        while (c.state() == CustodianBrain.State.STAGGER && ticks < 200) {
            tick(c);
            ticks++;
        }
        check("stagger lasts " + service.tuning().custodian().staggerTicks() + "t",
                Math.abs(ticks - service.tuning().custodian().staggerTicks()) <= 1, "ticks " + ticks);
        StaggerHub.poiseHit(z, null, service.tuning().custodian().poise() + 1);
        check("poise break staggers", c.state() == CustodianBrain.State.STAGGER, "state " + c.state());
    }

    private void rage() {
        CustodianBrain c = custodian(0, 0, 0);
        Zombie z = (Zombie) c.mob();
        Zombie back = dummy(0, -2);
        z.setHealth(17);
        z.setNoDamageTicks(0);
        z.damage(3, back);
        AttributeInstance scale = z.getAttribute(Attribute.SCALE);
        check("rage at 40% (scale +0.1)", c.raged() && scale != null && Math.abs(scale.getBaseValue()
                - service.tuning().custodian().scale() - service.tuning().custodian().rageScaleBonus()) < 0.001,
                "raged " + c.raged() + " hp " + z.getHealth());
        moveTo(z, facing(0, 0, 0));
        z.setRotation(0, 0);
        Zombie target = dummy(0, 2.2);
        c.forceTarget(target);
        c.forceAttack(CustodianAttack.CLEAVE);
        tick(c);
        drive(c, 60, () -> c.state() == CustodianBrain.State.ACTIVE);
        drive(c, 10, () -> c.state() != CustodianBrain.State.ACTIVE);
        check("rage: cleave branches into a second cleave, shield stays low",
                c.state() == CustodianBrain.State.WINDUP && c.comboIndex() == 1 && c.shieldLowered(),
                "state " + c.state() + " combo " + c.comboIndex());
        int second = 0;
        while (c.state() == CustodianBrain.State.WINDUP && second < 100) {
            tick(c);
            second++;
        }
        check("second cleave has its own " + service.tuning().custodian().comboWindup() + "t wind-up",
                Math.abs(second - service.tuning().custodian().comboWindup()) <= 1, "ticks " + second);
        drive(c, 10, () -> c.state() != CustodianBrain.State.ACTIVE);
        int winded = 0;
        boolean wasWinded = c.state() == CustodianBrain.State.WINDED;
        while (c.state() == CustodianBrain.State.WINDED && winded < 200) {
            tick(c);
            winded++;
        }
        check("combo ends winded for " + service.tuning().custodian().windedTicks() + "t", wasWinded
                && Math.abs(winded - service.tuning().custodian().windedTicks()) <= 1, "ticks " + winded);
        c.calm();
        check("calm leaves rage", !c.raged() && Math.abs(scale.getBaseValue() - service.tuning().custodian().scale()) < 0.001, "");
    }

    private void escort() {
        CustodianBrain c = custodian(0, 0, 0);
        ScribeBrain s = scribe(-5, 0, -90);
        Zombie target = dummy(5, 0);
        check("custodian finds its scribe", service.escortFor(c) == s, "");
        Location point = c.positionPoint(target, sim);
        double fromScribe = BoundBrain.horizontal(point, s.mob().getLocation());
        double toward = point.getX() - s.mob().getLocation().getX();
        check("without a token it stands 2 blocks from the scribe toward the player",
                Math.abs(fromScribe - service.tuning().custodian().escortDistance()) < 0.05 && toward > 0,
                "point " + point.getX() + " " + point.getZ());
    }

    // ---- scribe ----

    /** Windup ticks of the last {@link #fire}, -1 if no bolt came. */
    private int lastWindup = -1;

    private InkBolt fire(ScribeBrain s) {
        s.forceAttack(ScribeAttack.BOLT);
        int before = s.bolts;
        drive(s, 80, () -> s.state() == ScribeBrain.State.BOLT_WINDUP);
        int windup = 0;
        while (s.bolts == before && windup < 100) {
            tick(s);
            windup++;
        }
        lastWindup = s.bolts == before ? -1 : windup;
        return service.bolts().isEmpty() ? null : service.bolts().getLast();
    }

    private void flyBolt(InkBolt bolt, int max, Runnable each) {
        for (int i = 0; i < max && !bolt.done(); i++) {
            sim++;
            service.useClock(sim);
            bolt.step();
            if (each != null) {
                each.run();
            }
        }
    }

    private void inkBolt() {
        ScribeBrain s = scribe(-5, 0, -90);
        Zombie target = dummy(4, 0);
        s.forceTarget(target);
        InkBolt bolt = fire(s);
        check("ink bolt fired after the " + service.tuning().scribe().boltWindup() + "t telegraph with the ranged token",
                bolt != null && Math.abs(lastWindup - service.tuning().scribe().boltWindup()) <= 1
                && service.ranged().holds(s.evoker().getUniqueId()) && s.state() == ScribeBrain.State.BOLT_WINDOW,
                "state " + s.state() + " windup " + lastWindup);
        if (bolt == null) {
            return;
        }
        check("orb and hitbox are transients", Transients.isTransient(bolt.orb()) && !bolt.orb().isPersistent()
                && Transients.isTransient(bolt.hitbox()) && bolt.hitbox().getInteractionWidth() > 0.5, "");
        double hp = target.getHealth();
        double[] steps = {Double.MAX_VALUE, 0};
        flyBolt(bolt, 80, () -> {
            if (!bolt.done()) {
                steps[0] = Math.min(steps[0], bolt.lastStep);
                steps[1] = Math.max(steps[1], bolt.lastStep);
            }
        });
        double speed = service.tuning().scribe().boltSpeed();
        check("ink bolt flies 0.35 b/t", steps[1] > 0 && Math.abs(steps[0] - speed) < 0.02
                && Math.abs(steps[1] - speed) < 0.02, "min " + steps[0] + " max " + steps[1]);
        PotionEffect slow = target.getPotionEffect(PotionEffectType.SLOWNESS);
        check("ink bolt hit: 4 damage + Slowness I", "hit".equals(bolt.outcome) && target.getHealth() < hp - 2
                && slow != null && slow.getAmplifier() == 0, "outcome " + bolt.outcome + " lost " + (hp - target.getHealth()));
        check("ranged token freed after the bolt", !service.ranged().holds(s.evoker().getUniqueId()), "");

        target.removePotionEffect(PotionEffectType.SLOWNESS);
        InkBolt turning = fire(s);
        if (turning != null) {
            int[] n = {0};
            flyBolt(turning, 100, () -> {
                if (++n[0] == 6) {
                    moveTo(target, at(4, 3));
                }
            });
            check("homing turns at most 4 deg/tick", turning.maxTurn > 0.5
                    && turning.maxTurn <= service.tuning().scribe().boltTurn() + 0.01, "max turn " + turning.maxTurn
                    + " outcome " + turning.outcome);
        } else {
            check("second bolt fired", false, "");
        }
        moveTo(target, at(4, 0));

        Block wall = end.getBlockAt(X, Y, Z);
        Block wallTop = end.getBlockAt(X, Y + 1, Z);
        InkBolt blocked = fire(s);
        wall.setType(Material.END_STONE, false);
        wallTop.setType(Material.END_STONE, false);
        if (blocked != null) {
            flyBolt(blocked, 100, null);
            check("ink bolt stops on blocks", "block".equals(blocked.outcome), "outcome " + blocked.outcome);
        } else {
            check("third bolt fired", false, "");
        }
        wall.setType(Material.AIR, false);
        wallTop.setType(Material.AIR, false);

        InkBolt back = fire(s);
        if (back != null) {
            flyBolt(back, 6, null);
            back.reflect(null);
            check("reflect frees the ranged token", !service.ranged().holds(s.evoker().getUniqueId()), "");
            flyBolt(back, 100, null);
            check("reflected bolt staggers its scribe", "staggered".equals(back.outcome)
                    && s.state() == ScribeBrain.State.STAGGER, "outcome " + back.outcome + " state " + s.state());
        } else {
            check("fourth bolt fired", false, "");
        }
        check("no ink bolt left flying", service.bolts().isEmpty(), "bolts " + service.bolts().size());
    }

    private void binding() {
        ScribeBrain s = scribe(-5, 0, -90);
        Zombie target = dummy(4, 0);
        s.forceTarget(target);
        double hp = target.getHealth();
        s.forceAttack(ScribeAttack.BINDING);
        drive(s, 60, () -> s.state() == ScribeBrain.State.CHANNEL);
        check("binding script channels", s.state() == ScribeBrain.State.CHANNEL
                && service.ranged().holds(s.evoker().getUniqueId()), "state " + s.state());
        for (int i = 0; i < 10; i++) {
            tick(s);
        }
        s.evoker().setNoDamageTicks(0);
        s.evoker().damage(1, target);
        check("any hit interrupts the binding (exhausted)", s.state() == ScribeBrain.State.EXHAUSTED
                && s.interrupts == 1 && !service.ranged().holds(s.evoker().getUniqueId()), "state " + s.state());
        for (int i = 0; i < 40; i++) {
            tick(s);
        }
        check("interrupted binding deals nothing", Math.abs(target.getHealth() - hp) < 0.001
                && !target.hasPotionEffect(PotionEffectType.SLOWNESS), "");

        s.forceAttack(ScribeAttack.BINDING);
        drive(s, 80, () -> s.state() == ScribeBrain.State.CHANNEL);
        tick(s);
        List<Block> wall = List.of(end.getBlockAt(X, Y, Z), end.getBlockAt(X, Y + 1, Z), end.getBlockAt(X, Y + 2, Z));
        for (Block b : wall) {
            b.setType(Material.END_STONE, false);
        }
        tick(s);
        check("broken line of sight interrupts the binding", s.state() == ScribeBrain.State.EXHAUSTED
                && s.interrupts == 2, "state " + s.state() + " interrupts " + s.interrupts);
        for (Block b : wall) {
            b.setType(Material.AIR, false);
        }

        s.forceAttack(ScribeAttack.BINDING);
        drive(s, 80, () -> s.state() == ScribeBrain.State.CHANNEL);
        int channel = 0;
        while (s.state() == ScribeBrain.State.CHANNEL && channel < 100) {
            tick(s);
            channel++;
        }
        PotionEffect slow = target.getPotionEffect(PotionEffectType.SLOWNESS);
        check("binding completes after " + service.tuning().scribe().bindingChannel()
                        + "t: 5 unblockable damage + Slowness IV", Math.abs(channel - service.tuning().scribe().bindingChannel()) <= 1
                        && target.getHealth() < hp - 3 && slow != null && slow.getAmplifier() == 3
                        && s.state() == ScribeBrain.State.EXHAUSTED,
                "channel " + channel + " lost " + (hp - target.getHealth()) + " state " + s.state());
    }

    private void pages() {
        ScribeBrain s = scribe(-5, 0, -90);
        Zombie target = dummy(4, 0);
        s.forceTarget(target);
        s.forceAttack(ScribeAttack.SUMMON);
        drive(s, 60, () -> s.state() == ScribeBrain.State.SUMMON);
        int windup = 0;
        while (s.state() == ScribeBrain.State.SUMMON && windup < 100) {
            tick(s);
            windup++;
        }
        List<PageBrain> mine = new ArrayList<>();
        for (PageBrain p : service.pages()) {
            if (p.owner() == s) {
                mine.add(p);
                SPAWNED.add(p.vex().getUniqueId());
            }
        }
        check("summon: 30t telegraph, then 2-3 pages", Math.abs(windup - service.tuning().scribe().summonWindup()) <= 1
                && mine.size() >= service.tuning().scribe().summonMin()
                && mine.size() <= service.tuning().scribe().summonMax(), "windup " + windup + " pages " + mine.size());
        boolean shaped = !mine.isEmpty();
        for (PageBrain p : mine) {
            Vex v = p.vex();
            List<Entity> riders = v.getPassengers();
            shaped &= v.isInvisible() && !v.isPersistent() && v.hasLimitedLifetime()
                    && Math.abs(v.getHealth() - service.tuning().page().health()) < 0.01
                    && riders.size() == 1 && riders.getFirst() instanceof ItemDisplay d
                    && d.getItemStack().getType() == Material.PAPER && Transients.isTransient(d)
                    && !Bukkit.getMobGoals().hasGoal(v, VanillaGoal.VEX_CHARGE_ATTACK)
                    && StaggerHub.isRegistered(v);
        }
        check("page: invisible vex, paper display, 4 HP, limited life, no vanilla charge", shaped, "");
        s.forceAttack(ScribeAttack.SUMMON);
        drive(s, 80, () -> s.state() == ScribeBrain.State.SUMMON_WINDOW && s.summons >= 2);
        check("at most 3 pages alive", service.pagesOf(s) <= service.tuning().scribe().summonMaxAlive(),
                "pages " + service.pagesOf(s));
        for (PageBrain p : service.pages()) {
            SPAWNED.add(p.vex().getUniqueId());
        }

        PageBrain first = mine.isEmpty() ? null : mine.getFirst();
        if (first != null) {
            moveTo(first.vex(), at(3, 0).add(0, 1, 0));
            for (int i = 0; i < 3 && first.state() == PageBrain.State.HOVER; i++) {
                sim++;
                service.useClock(sim);
                first.step(sim);
            }
            check("page attack starts with a melee token", first.state() == PageBrain.State.WINDUP
                    && service.melee().holds(first.vex().getUniqueId()), "state " + first.state());
        }

        List<Vex> vexes = new ArrayList<>();
        List<ItemDisplay> sheets = new ArrayList<>();
        for (PageBrain p : service.pages()) {
            if (p.owner() == s) {
                vexes.add(p.vex());
                sheets.add(p.paper());
            }
        }
        s.evoker().setHealth(0);
        boolean gone = !vexes.isEmpty();
        for (Vex v : vexes) {
            gone &= !v.isValid();
        }
        for (ItemDisplay d : sheets) {
            gone &= !d.isValid();
        }
        check("pages dissolve when their scribe dies", gone && service.pagesOf(s) == 0, "");
        boolean totem = false;
        for (Item item : end.getNearbyEntitiesByType(Item.class, s.evoker().getLocation(), 3)) {
            totem |= item.getItemStack().getType() == Material.TOTEM_OF_UNDYING;
        }
        check("scribe drops no totem", !totem, "");
    }

    // ---- leash ----

    private void leash() {
        CustodianBrain c = custodian(0, 0, 0);
        Zombie target = dummy(0, 6);
        c.forceTarget(target);
        tick(c);
        boolean engaged = c.state() == CustodianBrain.State.CHASE;
        Location far = at(20, 0);
        c.setHome(new int[] {far.getBlockX(), far.getBlockY(), far.getBlockZ()});
        tick(c);
        check("leash: beyond 16 blocks from home it drops the target and walks back", engaged
                && c.returning() && c.forcedTarget() == null && c.state() == CustodianBrain.State.RETURN,
                "state " + c.state() + " returning " + c.returning() + " engaged " + engaged);
        c.setHome(new int[] {X, Y, Z});
        tick(c);
        check("back home it stands guard", !c.returning(), "state " + c.state());
    }

    // ---- pad and cleanup ----

    private interface XYZ {
        void at(int x, int y, int z);
    }

    private static void forBox(XYZ action) {
        for (int x = X - PAD; x <= X + PAD; x++) {
            for (int y = Y - 1; y <= Y + 4; y++) {
                for (int z = Z - PAD; z <= Z + PAD; z++) {
                    action.at(x, y, z);
                }
            }
        }
    }

    private void snapshot(List<BlockData> blocks) {
        forBox((x, y, z) -> blocks.add(end.getBlockAt(x, y, z).getBlockData()));
    }

    private void restore(List<BlockData> blocks) {
        int[] i = {0};
        forBox((x, y, z) -> end.getBlockAt(x, y, z).setBlockData(blocks.get(i[0]++), false));
    }

    private void buildPad() {
        forBox((x, y, z) -> end.getBlockAt(x, y, z).setType(y == Y - 1 ? Material.END_STONE : Material.AIR, false));
    }

    private void removeSpawned() {
        for (UUID id : new ArrayList<>(SPAWNED)) {
            Entity e = Bukkit.getEntity(id);
            if (e == null) {
                continue;
            }
            PageBrain page = service.page(e);
            if (page != null) {
                service.dissolvePage(page, false);
            }
            if (service.brain(e) != null) {
                service.forget(e, false);
            }
            if (e.isValid()) {
                e.remove();
            }
        }
        for (Item item : end.getNearbyEntitiesByType(Item.class, at(0, 0), PAD + 4)) {
            item.remove();
        }
    }

    private void cleanupChecks(String when) {
        int orphans = 0;
        int mobs = 0;
        for (Entity e : end.getNearbyEntities(at(0, 0), PAD + 8, 8, PAD + 8)) {
            if (!e.isValid()) {
                continue;
            }
            if (Transients.isTransient(e)) {
                orphans++;
            }
            if (SPAWNED.contains(e.getUniqueId()) || BoundService.isPage(e)) {
                mobs++;
            }
        }
        check("no orphan transients (" + when + ")", orphans == 0, orphans + " left");
        check("test entities removed (" + when + ")", mobs == 0, mobs + " left");
        boolean tracked = false;
        for (UUID id : SPAWNED) {
            Entity e = Bukkit.getEntity(id);
            for (BoundBrain b : service.brains()) {
                tracked |= b.mob().getUniqueId().equals(id);
            }
            for (PageBrain p : service.pages()) {
                tracked |= p.id().equals(id);
            }
            tracked |= service.melee().holds(id) || service.ranged().holds(id);
            if (e != null && StaggerHub.isRegistered(e)) {
                tracked = true;
            }
        }
        check("registries and tokens released (" + when + ")", !tracked && service.bolts().isEmpty(), "");
    }
}
