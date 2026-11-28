package violetarchive.bound;

import com.destroystokyo.paper.entity.ai.Goal;
import com.destroystokyo.paper.entity.ai.GoalKey;
import com.destroystokyo.paper.entity.ai.GoalType;
import java.util.EnumSet;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Vex;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;
import violetarchive.combat.CombatDamage;
import violetarchive.fx.Signals;

/**
 * A Page: an invisible Vex carrying a sheet of paper (item display), bound
 * to its Scribe. It hovers round the Scribe's target; with a melee token it
 * stops, flutters with white dust and a click for 12 ticks (aim locks 5
 * ticks before), then makes a short dash; first contact deals 2 blockable
 * damage. It moves by velocity (a Vex flies through blocks), never saves to
 * disk and dies with its Scribe.
 */
final class PageBrain implements Goal<Mob> {
    enum State { HOVER, WINDUP, DASH, RECOVERY, STAGGER }

    static final GoalKey<Mob> KEY = GoalKey.of(Mob.class, new NamespacedKey("violetarchive", "bound_page"));

    private final BoundService service;
    private final Vex vex;
    private final ItemDisplay paper;
    private final ScribeBrain owner;
    private final BoundTuning.Page t;
    private final double phase;
    private State state = State.HOVER;
    private long stateStart;
    private Vector locked;
    private boolean landed;
    private boolean flip;
    int windups;
    int hits;

    PageBrain(BoundService service, Vex vex, ItemDisplay paper, ScribeBrain owner) {
        this.service = service;
        this.vex = vex;
        this.paper = paper;
        this.owner = owner;
        this.t = service.tuning().page();
        long bits = vex.getUniqueId().getLeastSignificantBits();
        this.phase = ((bits >>> 11) / (double) (1L << 53)) * Math.PI * 2;
        this.stateStart = Bukkit.getCurrentTick();
    }

    Vex vex() {
        return vex;
    }

    ItemDisplay paper() {
        return paper;
    }

    ScribeBrain owner() {
        return owner;
    }

    State state() {
        return state;
    }

    static Transformation pose(float roll) {
        return new Transformation(new Vector3f(0, -0.35f, 0), new AxisAngle4f(roll, 0, 0, 1),
                new Vector3f(0.55f), new AxisAngle4f());
    }

    @Override
    public boolean shouldActivate() {
        return vex.isValid();
    }

    @Override
    public boolean shouldStayActive() {
        return vex.isValid();
    }

    @Override
    public GoalKey<Mob> getKey() {
        return KEY;
    }

    @Override
    public EnumSet<GoalType> getTypes() {
        return EnumSet.of(GoalType.MOVE, GoalType.LOOK, GoalType.JUMP);
    }

    @Override
    public void tick() {
        step(Bukkit.getCurrentTick());
    }

    void step(long now) {
        if (!vex.isValid()) {
            return;
        }
        if (!owner.mob().isValid() || owner.mob().isDead()) {
            service.dissolvePage(this, true);
            return;
        }
        int age = (int) (now - stateStart);
        LivingEntity target = owner.currentTarget();
        if (target != null && (!target.isValid() || target.getWorld() != vex.getWorld())) {
            target = null;
        }
        switch (state) {
            case HOVER -> hover(target, now);
            case WINDUP -> windup(target, now, age);
            case DASH -> dash(now, age);
            case RECOVERY -> {
                vex.setVelocity(vex.getVelocity().multiply(0.5));
                if (age >= t.recoveryTicks()) {
                    enter(State.HOVER, now);
                }
            }
            case STAGGER -> {
                vex.setVelocity(new Vector(0, -0.02, 0));
                if (age >= t.staggerTicks()) {
                    enter(State.HOVER, now);
                }
            }
        }
    }

    private void hover(LivingEntity target, long now) {
        Location anchor = target != null ? target.getLocation() : owner.mob().getLocation();
        double a = phase + now * 0.05;
        Location point = anchor.clone().add(Math.cos(a) * t.hoverRadius(), 1.4, Math.sin(a) * t.hoverRadius());
        steerTo(point, t.hoverSpeed());
        if (now % 6 == 0) {
            flutter(0.25f, 6);
        }
        if (target == null) {
            return;
        }
        double dist = vex.getLocation().distance(target.getLocation().add(0, target.getHeight() / 2, 0));
        if (dist <= t.attackRange() && vex.hasLineOfSight(target)
                && service.melee().tryAcquire(target.getUniqueId(), vex.getUniqueId(), now)) {
            enter(State.WINDUP, now);
            windups++;
            locked = null;
            landed = false;
            vex.setVelocity(new Vector());
            Signals.lightClick(vex.getLocation());
        }
    }

    private void windup(LivingEntity target, long now, int age) {
        vex.setVelocity(new Vector());
        if (age % 2 == 0) {
            flutter(flip ? 0.6f : -0.6f, 2);
            flip = !flip;
            Signals.blockable(vex.getLocation().add(0, 0.4, 0), 3);
        }
        int lockAt = t.windupTicks() - t.lockTicks();
        if (age >= lockAt && locked == null) {
            Location from = vex.getLocation().add(0, 0.4, 0);
            Location to = target != null ? target.getLocation().add(0, target.getHeight() / 2, 0)
                    : from.clone().add(vex.getLocation().getDirection());
            locked = to.toVector().subtract(from.toVector());
            if (locked.lengthSquared() < 1.0E-4) {
                locked = new Vector(1, 0, 0);
            }
            locked.normalize();
            Signals.lightClick(vex.getLocation());
        }
        if (age >= t.windupTicks()) {
            enter(State.DASH, now);
            vex.setCharging(true);
        }
    }

    private void dash(long now, int age) {
        if (locked != null) {
            vex.setVelocity(locked.clone().multiply(t.dashSpeed()));
        }
        if (!landed) {
            BoundingBox box = vex.getBoundingBox().expand(0.2);
            for (LivingEntity v : candidates()) {
                if (box.overlaps(v.getBoundingBox())) {
                    CombatDamage.hit(vex, vex, v, t.damage(), true);
                    landed = true;
                    hits++;
                    break;
                }
            }
        }
        if (age >= t.dashTicks()) {
            vex.setCharging(false);
            service.melee().release(vex.getUniqueId());
            enter(State.RECOVERY, now);
        }
    }

    private java.util.List<LivingEntity> candidates() {
        java.util.List<LivingEntity> out = new java.util.ArrayList<>();
        for (Player p : vex.getLocation().getNearbyPlayers(3)) {
            if (BoundBrain.eligible(p)) {
                out.add(p);
            }
        }
        LivingEntity test = owner.forcedTarget();
        if (test != null && test.isValid()) {
            out.add(test);
        }
        return out;
    }

    void stagger(long now) {
        service.melee().release(vex.getUniqueId());
        vex.setCharging(false);
        enter(State.STAGGER, now);
        flutter(1.2f, 4);
    }

    private void steerTo(Location point, double speed) {
        Vector v = point.toVector().subtract(vex.getLocation().toVector());
        double len = v.length();
        if (len > speed) {
            v.multiply(speed / len);
        }
        vex.setVelocity(v);
    }

    private void flutter(float roll, int ticks) {
        if (!paper.isValid()) {
            return;
        }
        paper.setInterpolationDelay(0);
        paper.setInterpolationDuration(ticks);
        paper.setTransformation(pose(roll));
    }

    private void enter(State next, long now) {
        state = next;
        stateStart = now;
    }

    UUID id() {
        return vex.getUniqueId();
    }
}
