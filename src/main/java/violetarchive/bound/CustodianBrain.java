package violetarchive.bound;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Zombie;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;
import violetarchive.combat.CombatDamage;
import violetarchive.combat.Poise;
import violetarchive.core.Ticks;
import violetarchive.fx.Signals;

/**
 * The Archive Custodian: a heavy shield-bearer on a Zombie.
 *
 * <p>States: IDLE / RETURN / CHASE (guard up: frontal hits are blocked) →
 * WINDUP (tracks the target, then the facing locks {@code lock} ticks before
 * the hit and is never turned again) → ACTIVE (one hit test with the locked
 * yaw) → RECOVERY (the punish window, guard down) → CHASE. In rage the
 * Cleave chains into a second cleave and ends WINDED. A poise break or parry
 * sends it to STAGGER (guard down, extra damage). During the Cleave wind-up
 * it has super armour: no knockback, and a poise break waits until the blow
 * is done.
 */
final class CustodianBrain extends BoundBrain {
    enum State { IDLE, CHASE, WINDUP, ACTIVE, RECOVERY, WINDED, STAGGER, RETURN }

    static final int ACTIVE_TICKS = 3;
    private static final int REPATH_TICKS = 5;
    private static final double CIRCLING_THRESHOLD = 60;

    private final Zombie zombie;
    private final BoundTuning.Custodian t;
    private final CustodianPicker picker;
    private final CircleWatch circle = new CircleWatch(CIRCLING_THRESHOLD);
    private final List<CustodianAttack> recent = new ArrayList<>(2);
    private final double orbitRadius;
    private final double orbitPhase;
    private State state = State.IDLE;
    private CustodianAttack current;
    private CustodianAttack forcedAttack;
    private int comboIndex;
    private float lockedYaw = Float.NaN;
    private boolean pendingStagger;
    private boolean raged;
    private ItemStack loweredShield;
    private long lastPath = Ticks.NEVER;
    private long blockingSince = -1;
    private long lastFx = Ticks.NEVER;
    int windups;
    int hitsLanded;
    int staggers;

    CustodianBrain(BoundService service, Zombie zombie) {
        super(service, zombie, new Poise(service.tuning().custodian().poise(),
                service.tuning().custodian().poiseRegenDelay(), service.tuning().custodian().poiseRegen()));
        this.zombie = zombie;
        this.t = tuning.custodian();
        this.picker = new CustodianPicker(t.bashReach(), t.sweepRadius(), t.cleaveLength());
        long bits = zombie.getUniqueId().getLeastSignificantBits();
        double unit = (bits >>> 11) / (double) (1L << 53);
        this.orbitRadius = t.circleMin() + unit * (t.circleMax() - t.circleMin());
        this.orbitPhase = unit * Math.PI * 2;
        AttributeInstance max = zombie.getAttribute(Attribute.MAX_HEALTH);
        if (max != null && zombie.getHealth() <= max.getValue() * t.rageFraction()) {
            raged = true;
            applyScale();
        }
    }

    @Override
    String kind() {
        return BoundKeys.CUSTODIAN;
    }

    @Override
    String stateName() {
        return state.name();
    }

    State state() {
        return state;
    }

    CustodianAttack current() {
        return current;
    }

    int comboIndex() {
        return comboIndex;
    }

    float lockedYaw() {
        return lockedYaw;
    }

    boolean raged() {
        return raged;
    }

    CustodianPicker picker() {
        return picker;
    }

    /** Debug: start this attack as soon as a token is granted, from any distance. */
    void forceAttack(CustodianAttack attack) {
        forcedAttack = attack;
    }

    /** Guard is up while it is not attacking, recovering, winded or staggered. */
    boolean guarding() {
        return state == State.IDLE || state == State.CHASE || state == State.RETURN;
    }

    /** Super armour: the Cleave wind-up and its blow cannot be knocked back. */
    boolean superArmour() {
        return current == CustodianAttack.CLEAVE && (state == State.WINDUP || state == State.ACTIVE);
    }

    @Override
    boolean staggered() {
        return state == State.STAGGER;
    }

    // ---- step ----

    @Override
    void step(long now) {
        if (!zombie.isValid()) {
            return;
        }
        steps++;
        poise.tick();
        if (raged && now - lastFx >= 5) {
            lastFx = now;
            Location head = zombie.getEyeLocation().add(0, 0.35, 0);
            zombie.getWorld().spawnParticle(Particle.SOUL_FIRE_FLAME, head, 2, 0.18, 0.1, 0.18, 0.01);
        }
        int age = (int) (now - stateStart);
        switch (state) {
            case WINDUP -> windup(now, age);
            case ACTIVE -> active(now, age);
            case RECOVERY -> {
                hold();
                if (current == CustodianAttack.CLEAVE && age % 5 == 0) {
                    stuckAxeFx();
                }
                if (current == null || age >= recoveryTicks(current)) {
                    endAttack(now);
                }
            }
            case WINDED -> {
                hold();
                if (age % 6 == 0) {
                    Location head = zombie.getEyeLocation().add(zombie.getLocation().getDirection().multiply(0.3));
                    zombie.getWorld().spawnParticle(Particle.CLOUD, head, 3, 0.1, 0.05, 0.1, 0.01);
                }
                if (age >= t.windedTicks()) {
                    endAttack(now);
                }
            }
            case STAGGER -> {
                hold();
                if (age % 10 == 0) {
                    zombie.getWorld().spawnParticle(Particle.CRIT, zombie.getEyeLocation(), 4, 0.3, 0.2, 0.3, 0.05);
                }
                if (age >= t.staggerTicks()) {
                    poise.reset();
                    enter(State.CHASE, now);
                }
            }
            default -> navigate(now);
        }
    }

    private void navigate(long now) {
        LivingEntity target = engage(now);
        if (returning) {
            setState(State.RETURN, now);
            return;
        }
        if (target == null) {
            setState(State.IDLE, now);
            circle.reset();
            return;
        }
        setState(State.CHASE, now);
        Location me = zombie.getLocation();
        Location it = target.getLocation();
        double dx = it.getX() - me.getX();
        double dz = it.getZ() - me.getZ();
        double dist = Math.hypot(dx, dz);
        float bearing = GuardArc.yawTowards(dx, dz);
        double angle = GuardArc.yawDelta(yaw(), bearing);
        boolean circling = circle.update(bearing);
        CustodianAttack pick = forcedAttack != null ? forcedAttack
                : picker.pick(dist, angle, circling, turtling(target, now), recent,
                ThreadLocalRandom.current().nextDouble());
        UUID tid = target.getUniqueId();
        if (pick != null && zombie.hasLineOfSight(target)
                && service.melee().tryAcquire(tid, zombie.getUniqueId(), now)) {
            forcedAttack = null;
            startWindup(pick, target, now, 0);
            return;
        }
        face(target);
        zombie.lookAt(target);
        if (now - lastPath < REPATH_TICKS) {
            return;
        }
        lastPath = now;
        if (service.melee().holds(zombie.getUniqueId()) || service.melee().available(tid, now)) {
            zombie.getPathfinder().moveTo(target, t.chaseSpeed());
        } else {
            zombie.getPathfinder().moveTo(positionPoint(target, now), t.chaseSpeed());
        }
    }

    /**
     * Where to stand without a token: between the target and a Scribe of the
     * same group if one is near (2 blocks from the Scribe toward the target),
     * otherwise on its own circle 4-6 blocks round the target.
     */
    Location positionPoint(LivingEntity target, long now) {
        ScribeBrain scribe = service.escortFor(this);
        if (scribe != null) {
            return escortPoint(scribe.mob().getLocation(), target.getLocation(), t.escortDistance());
        }
        double angle = orbitPhase + now * 0.03;
        return target.getLocation().add(Math.cos(angle) * orbitRadius, 0, Math.sin(angle) * orbitRadius);
    }

    static Location escortPoint(Location scribe, Location target, double distance) {
        Vector toward = target.toVector().subtract(scribe.toVector()).setY(0);
        if (toward.lengthSquared() < 1.0E-4) {
            return scribe.clone();
        }
        toward.normalize().multiply(Math.min(distance, horizontal(scribe, target)));
        return scribe.clone().add(toward);
    }

    private boolean turtling(LivingEntity target, long now) {
        if (target instanceof Player player && player.isBlocking()) {
            if (blockingSince < 0) {
                blockingSince = now;
            }
            return now - blockingSince >= 20;
        }
        blockingSince = -1;
        return false;
    }

    // ---- attacks ----

    void startWindup(CustodianAttack attack, LivingEntity target, long now, int combo) {
        current = attack;
        comboIndex = combo;
        lockedYaw = Float.NaN;
        windups++;
        enter(State.WINDUP, now);
        hold();
        zombie.setAggressive(true);
        if (target != null) {
            face(target);
        }
        Location at = zombie.getLocation();
        if (attack == CustodianAttack.CLEAVE) {
            lowerShield();
            Signals.heavyHum(at);
        } else {
            Signals.lightClick(at);
        }
    }

    int windupTicks() {
        if (current == null) {
            return 0;
        }
        return switch (current) {
            case BASH -> t.bashWindup();
            case SWEEP -> t.sweepWindup();
            case CLEAVE -> comboIndex > 0 ? t.comboWindup() : t.cleaveWindup();
        };
    }

    int lockTicks() {
        return switch (current) {
            case BASH -> t.bashLock();
            case SWEEP -> t.sweepLock();
            case CLEAVE -> t.cleaveLock();
        };
    }

    int recoveryTicks(CustodianAttack attack) {
        return switch (attack) {
            case BASH -> t.bashRecovery();
            case SWEEP -> t.sweepRecovery();
            case CLEAVE -> t.cleaveRecovery();
        };
    }

    private void windup(long now, int age) {
        hold();
        LivingEntity target = currentTarget();
        int windup = windupTicks();
        int lockAt = windup - lockTicks();
        if (age < lockAt) {
            if (target != null && target.getWorld() == zombie.getWorld()) {
                face(target);
            }
        } else {
            if (Float.isNaN(lockedYaw)) {
                lockedYaw = target != null && target.getWorld() == zombie.getWorld()
                        ? GuardArc.yawTowards(target.getLocation().getX() - zombie.getLocation().getX(),
                        target.getLocation().getZ() - zombie.getLocation().getZ())
                        : yaw();
                if (current.blockable()) {
                    Signals.lightClick(zombie.getLocation());
                }
            }
            turn(zombie, lockedYaw);
        }
        if (age % 3 == 0) {
            telegraphFx(age >= lockAt);
        }
        if (current == CustodianAttack.CLEAVE && age == windup / 2) {
            Signals.heavyHum(zombie.getLocation());
        }
        if (age >= windup) {
            enter(State.ACTIVE, now);
            execute();
        }
    }

    private void telegraphFx(boolean locked) {
        Location at = zombie.getLocation();
        float facing = locked ? lockedYaw : yaw();
        Vector fwd = forward(facing);
        switch (current) {
            case BASH -> {
                Signals.blockable(at.clone().add(fwd.clone().multiply(0.6)).add(0, 1.1, 0), 4);
                if (locked) {
                    Location tip = at.clone().add(fwd.clone().multiply(t.bashReach())).add(0, 0.2, 0);
                    Signals.line(at.clone().add(0, 0.2, 0), tip, Signals.PALE, 0.4);
                }
            }
            case SWEEP -> {
                Signals.blockable(at.clone().add(rightOf(fwd).multiply(0.6)).add(0, 1.3, 0), 4);
                if (locked) {
                    arcDust(at.clone().add(0, 0.2, 0), facing, t.sweepRadius(), t.sweepArc());
                }
            }
            case CLEAVE -> {
                Signals.unblockable(at.clone().add(rightOf(fwd).multiply(0.4)).add(0, 2.3, 0), 5);
                if (locked) {
                    Location tip = at.clone().add(fwd.clone().multiply(t.cleaveLength())).add(0, 0.15, 0);
                    Signals.line(at.clone().add(0, 0.15, 0), tip, Signals.DANGER, 0.35);
                }
            }
        }
    }

    private void arcDust(Location center, float facing, double radius, double arcDeg) {
        var dust = new Particle.DustOptions(Signals.PALE, 0.8f);
        int points = 9;
        for (int i = 0; i < points; i++) {
            double yaw = facing - arcDeg / 2 + arcDeg * i / (points - 1);
            Vector dir = forward((float) yaw).multiply(radius);
            center.getWorld().spawnParticle(Particle.DUST, center.clone().add(dir), 1, 0, 0, 0, 0, dust);
        }
    }

    /** The active frame: one hit test with the locked yaw. */
    private void execute() {
        Location o = zombie.getLocation();
        float facing = Float.isNaN(lockedYaw) ? yaw() : lockedYaw;
        Vector fwd = forward(facing);
        World w = zombie.getWorld();
        switch (current) {
            case BASH -> {
                zombie.swingOffHand();
                Vector push = fwd.clone().multiply(0.45);
                push.setY(0.1);
                zombie.setVelocity(push);
                w.playSound(o, Sound.ITEM_SHIELD_BLOCK, SoundCategory.HOSTILE, 1f, 0.7f);
                for (LivingEntity v : victims(t.bashReach() + 2)) {
                    if (inShape(o, v, facing)) {
                        CombatDamage.hit(zombie, zombie, v, t.bashDamage(), true);
                        CombatDamage.pushAway(v, o, t.bashKnockback());
                        hitsLanded++;
                    }
                }
            }
            case SWEEP -> {
                zombie.swingMainHand();
                w.playSound(o, Sound.ENTITY_PLAYER_ATTACK_SWEEP, SoundCategory.HOSTILE, 1f, 0.8f);
                w.spawnParticle(Particle.SWEEP_ATTACK, o.clone().add(fwd.clone().multiply(1.5)).add(0, 1, 0), 1);
                for (LivingEntity v : victims(t.sweepRadius() + 2)) {
                    if (inShape(o, v, facing)) {
                        CombatDamage.hit(zombie, zombie, v, t.sweepDamage(), true);
                        hitsLanded++;
                    }
                }
            }
            case CLEAVE -> {
                zombie.swingMainHand();
                w.playSound(o, Sound.ENTITY_IRON_GOLEM_ATTACK, SoundCategory.HOSTILE, 1.2f, 0.6f);
                w.playSound(o, Sound.BLOCK_ANVIL_LAND, SoundCategory.HOSTILE, 0.6f, 0.6f);
                stuckAxeFx();
                for (LivingEntity v : victims(t.cleaveLength() + 2)) {
                    if (inShape(o, v, facing)) {
                        CombatDamage.hit(zombie, zombie, v, t.cleaveDamage(), false);
                        hitsLanded++;
                    }
                }
            }
        }
    }

    /** True if {@code v} stands in the current attack's shape for the given facing. */
    boolean inShape(Location origin, LivingEntity v, float facing) {
        Location at = v.getLocation();
        if (Math.abs(at.getY() - origin.getY()) > 2.2) {
            return false;
        }
        double dx = at.getX() - origin.getX();
        double dz = at.getZ() - origin.getZ();
        return switch (current) {
            case BASH -> HitShapes.inLine(facing, dx, dz, t.bashReach(), t.bashWidth());
            case SWEEP -> HitShapes.inArc(facing, dx, dz, t.sweepRadius(), t.sweepArc());
            case CLEAVE -> HitShapes.inLine(facing, dx, dz, t.cleaveLength(), t.cleaveWidth());
        };
    }

    private void stuckAxeFx() {
        float facing = Float.isNaN(lockedYaw) ? yaw() : lockedYaw;
        Location tip = zombie.getLocation().add(forward(facing).multiply(Math.min(1.6, t.cleaveLength()))).add(0, 0.1, 0);
        BlockData floor = tip.clone().add(0, -0.5, 0).getBlock().getBlockData();
        if (floor.getMaterial().isAir()) {
            floor = Material.END_STONE_BRICKS.createBlockData();
        }
        Signals.groundCrack(tip, floor, 8);
    }

    private void active(long now, int age) {
        if (!Float.isNaN(lockedYaw)) {
            turn(zombie, lockedYaw);
        }
        if (age < ACTIVE_TICKS) {
            return;
        }
        remember(current);
        switch (ComboBranch.after(current, raged, comboIndex)) {
            case NEXT_CLEAVE -> startWindup(CustodianAttack.CLEAVE, currentTarget(), now, 1);
            case WINDED -> {
                service.melee().release(zombie.getUniqueId());
                enter(State.WINDED, now);
                zombie.getWorld().playSound(zombie.getLocation(), Sound.ENTITY_RAVAGER_STUNNED,
                        SoundCategory.HOSTILE, 0.7f, 1.2f);
            }
            case RECOVER -> {
                service.melee().release(zombie.getUniqueId());
                enter(State.RECOVERY, now);
            }
        }
    }

    private void endAttack(long now) {
        restoreShield();
        zombie.setAggressive(false);
        comboIndex = 0;
        if (pendingStagger) {
            pendingStagger = false;
            stagger(now);
            return;
        }
        enter(State.CHASE, now);
    }

    private void remember(CustodianAttack attack) {
        recent.addFirst(attack);
        while (recent.size() > 2) {
            recent.removeLast();
        }
    }

    // ---- stagger, poise, rage ----

    @Override
    void poiseHit(double amount, long now) {
        if (amount == Double.POSITIVE_INFINITY) {
            stagger(now);
            return;
        }
        if (poise.damage(amount)) {
            if (superArmour()) {
                pendingStagger = true;
            } else {
                stagger(now);
            }
        }
    }

    @Override
    void stagger(long now) {
        service.melee().release(zombie.getUniqueId());
        restoreShield();
        zombie.setAggressive(false);
        current = null;
        comboIndex = 0;
        lockedYaw = Float.NaN;
        pendingStagger = false;
        staggers++;
        enter(State.STAGGER, now);
        hold();
        Signals.stagger(zombie.getLocation().add(0, 1.2, 0));
    }

    @Override
    void onDamaged(double healthAfter, long now) {
        AttributeInstance max = zombie.getAttribute(Attribute.MAX_HEALTH);
        if (!raged && max != null && healthAfter > 0 && healthAfter <= max.getValue() * t.rageFraction()) {
            enrage();
        }
    }

    /** Rage: roar, soul fire at the head, a little bigger; the Cleave becomes a two-hit combo. */
    void enrage() {
        raged = true;
        applyScale();
        Location head = zombie.getEyeLocation();
        zombie.getWorld().playSound(head, Sound.ENTITY_RAVAGER_ROAR, SoundCategory.HOSTILE, 1.2f, 0.9f);
        zombie.getWorld().spawnParticle(Particle.SOUL_FIRE_FLAME, head, 24, 0.3, 0.3, 0.3, 0.04);
    }

    /** Leaving rage after a full mend (the leash reset). */
    void calm() {
        if (raged) {
            raged = false;
            applyScale();
        }
    }

    private void applyScale() {
        AttributeInstance scale = zombie.getAttribute(Attribute.SCALE);
        if (scale != null) {
            scale.setBaseValue(t.scale() + (raged ? t.rageScaleBonus() : 0));
        }
    }

    // ---- shield ----

    /** The Cleave tell: the shield leaves the off hand until the blow is done. */
    private void lowerShield() {
        EntityEquipment eq = zombie.getEquipment();
        if (loweredShield == null && eq.getItemInOffHand().getType() == Material.SHIELD) {
            loweredShield = eq.getItemInOffHand().clone();
            eq.setItemInOffHand(null);
        }
    }

    private void restoreShield() {
        if (loweredShield != null) {
            zombie.getEquipment().setItemInOffHand(loweredShield);
            loweredShield = null;
        }
    }

    boolean shieldLowered() {
        return loweredShield != null;
    }

    @Override
    void forget() {
        service.melee().release(zombie.getUniqueId());
        restoreShield();
        if (zombie.isValid()) {
            zombie.setAggressive(false);
        }
    }

    // ---- bookkeeping ----

    private void enter(State next, long now) {
        state = next;
        stateStart = now;
    }

    /** Like enter, but keeps the clock when the state does not change. */
    private void setState(State next, long now) {
        if (state != next) {
            enter(next, now);
        }
    }

    static Vector forward(float yawDeg) {
        double yaw = Math.toRadians(yawDeg);
        return new Vector(-Math.sin(yaw), 0, Math.cos(yaw));
    }

    private static Vector rightOf(Vector fwd) {
        return new Vector(-fwd.getZ(), 0, fwd.getX());
    }

    @Override
    String describe(long now) {
        AttributeInstance max = zombie.getAttribute(Attribute.MAX_HEALTH);
        LivingEntity target = currentTarget();
        var melee = service.melee();
        return "custodian " + state + " steps " + steps + (current == null ? "" : " " + current + (comboIndex > 0 ? "#2" : ""))
                + " hp " + Math.round(zombie.getHealth()) + "/" + (max == null ? "?" : Math.round(max.getValue()))
                + " poise " + Math.round(poise.fraction() * 100) + "%"
                + " rage " + raged
                + " guard " + guarding()
                + " yaw " + Math.round(yaw()) + "/" + Math.round(zombie.getLocation().getYaw())
                + " token " + melee.holds(zombie.getUniqueId())
                + (target == null ? "" : " holders " + melee.holderCount(target.getUniqueId()) + "/" + melee.maxHolders()
                + " since-telegraph " + melee.sinceLastGrant(target.getUniqueId(), now))
                + " target " + targetName()
                + " home " + home[0] + " " + home[1] + " " + home[2]
                + (returning ? " returning" : "")
                + " at " + pos(zombie.getLocation());
    }
}
