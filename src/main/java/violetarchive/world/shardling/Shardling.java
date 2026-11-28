package violetarchive.world.shardling;

import com.destroystokyo.paper.entity.ai.Goal;
import com.destroystokyo.paper.entity.ai.GoalKey;
import com.destroystokyo.paper.entity.ai.GoalType;
import java.util.EnumSet;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Endermite;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;
import violetarchive.combat.CombatDamage;
import violetarchive.combat.Poise;
import violetarchive.combat.TokenCoordinator;
import violetarchive.core.Ticks;
import violetarchive.fx.Signals;

/**
 * One live Shardling: an Endermite whose vanilla movement and look goals are
 * replaced by this goal, wearing a small amethyst-cluster display on its back.
 *
 * <p>State machine: CHASE (approach when a token is free, otherwise circle
 * the target at 3-5 blocks) → WINDUP (12 ticks crouched, crystal glows white,
 * click; aim locks 5 ticks before release) → ACTIVE (short dash along the
 * locked line, 2 blockable damage on first contact) → RECOVERY (20 ticks
 * standing still: the punish window) → CHASE. A poise break sends it to
 * STAGGER. Timing uses the server tick, so it stays correct even when the
 * goal is ticked every other tick.
 */
public final class Shardling implements Goal<Endermite> {
    public enum State { CHASE, WINDUP, ACTIVE, RECOVERY, STAGGER }

    public static final GoalKey<Endermite> KEY =
            GoalKey.of(Endermite.class, new NamespacedKey("violetarchive", "shardling_brain"));
    private static final int REPATH_TICKS = 5;
    private static final double TARGET_RANGE = 24;

    private final Endermite mite;
    private final BlockDisplay shard;
    private final ShardlingTuning tuning;
    private final TokenCoordinator tokens;
    private final Poise poise;
    private final double orbitRadius;
    private final double orbitPhase;
    private State state = State.CHASE;
    private long stateStart = Bukkit.getCurrentTick();
    private long lastPath = Ticks.NEVER;
    private long lastFx = Ticks.NEVER;
    private Vector locked;
    private boolean landed;
    private UUID tokenTarget;
    private LivingEntity forcedTarget;
    private int steps;
    private int windups;
    long lastPlayerNear = Bukkit.getCurrentTick();

    Shardling(Endermite mite, BlockDisplay shard, ShardlingTuning tuning, TokenCoordinator tokens) {
        this.mite = mite;
        this.shard = shard;
        this.tuning = tuning;
        this.tokens = tokens;
        this.poise = new Poise(tuning.poise(), tuning.poiseRegenDelay(), tuning.poiseRegen());
        long bits = mite.getUniqueId().getLeastSignificantBits();
        double unit = (bits >>> 11) / (double) (1L << 53);
        this.orbitRadius = tuning.circleMin() + unit * (tuning.circleMax() - tuning.circleMin());
        this.orbitPhase = unit * Math.PI * 2;
    }

    /** Normal pose of the crystal: upright, a little smaller than a block. */
    static Transformation restPose() {
        return new Transformation(new Vector3f(-0.3f, 0.0f, -0.3f), new AxisAngle4f(),
                new Vector3f(0.6f, 0.6f, 0.6f), new AxisAngle4f());
    }

    private static Transformation crouchPose() {
        return new Transformation(new Vector3f(-0.36f, -0.08f, -0.36f), new AxisAngle4f(),
                new Vector3f(0.72f, 0.4f, 0.72f), new AxisAngle4f());
    }

    public Endermite mite() {
        return mite;
    }

    public BlockDisplay shard() {
        return shard;
    }

    public State state() {
        return state;
    }

    public Poise poise() {
        return poise;
    }

    public UUID tokenTarget() {
        return tokenTarget;
    }

    /** Brain steps taken so far (debug). */
    public int steps() {
        return steps;
    }

    /** Lunges started so far (debug). */
    public int windups() {
        return windups;
    }

    /** Debug/self-test: chase and lunge at this entity instead of the vanilla target. */
    public void forceTarget(LivingEntity entity) {
        forcedTarget = entity;
    }

    @Override
    public boolean shouldActivate() {
        return mite.isValid();
    }

    @Override
    public boolean shouldStayActive() {
        return mite.isValid();
    }

    @Override
    public GoalKey<Endermite> getKey() {
        return KEY;
    }

    @Override
    public EnumSet<GoalType> getTypes() {
        return EnumSet.of(GoalType.MOVE, GoalType.LOOK);
    }

    @Override
    public void tick() {
        step(Bukkit.getCurrentTick());
    }

    /** One brain step at server tick {@code now}. */
    void step(long now) {
        if (!mite.isValid()) {
            return;
        }
        steps++;
        mite.setLifetimeTicks(0);
        poise.tick();
        int age = (int) (now - stateStart);
        LivingEntity target = target();
        switch (state) {
            case CHASE -> chase(target, now);
            case WINDUP -> windup(target, now, age);
            case ACTIVE -> active(now, age);
            case RECOVERY -> {
                hold();
                if (age >= tuning.recoveryTicks()) {
                    enter(State.CHASE, now);
                }
            }
            case STAGGER -> {
                hold();
                if (age >= tuning.staggerTicks()) {
                    poise.reset();
                    enter(State.CHASE, now);
                }
            }
        }
    }

    private LivingEntity target() {
        if (forcedTarget != null) {
            return forcedTarget.isValid() && forcedTarget.getWorld() == mite.getWorld() ? forcedTarget : null;
        }
        LivingEntity target = mite.getTarget();
        if (!(target instanceof Player player) || !player.isValid() || player.getWorld() != mite.getWorld()) {
            return null;
        }
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) {
            return null;
        }
        if (player.getLocation().distanceSquared(mite.getLocation()) > TARGET_RANGE * TARGET_RANGE) {
            return null;
        }
        return player;
    }

    private void chase(LivingEntity target, long now) {
        if (target == null) {
            return;
        }
        UUID tid = target.getUniqueId();
        double dist = horizontal(target.getLocation(), mite.getLocation());
        if (dist <= tuning.lungeRange() && mite.hasLineOfSight(target)
                && tokens.tryAcquire(tid, mite.getUniqueId(), now)) {
            tokenTarget = tid;
            startWindup(now);
            return;
        }
        mite.lookAt(target);
        if (now - lastPath < REPATH_TICKS) {
            return;
        }
        lastPath = now;
        if (tokens.available(tid, now)) {
            mite.getPathfinder().moveTo(target, tuning.chaseSpeed());
        } else {
            mite.getPathfinder().moveTo(orbitPoint(target, now), tuning.chaseSpeed());
        }
    }

    private Location orbitPoint(LivingEntity target, long now) {
        double angle = orbitPhase + now * 0.03;
        return target.getLocation().add(Math.cos(angle) * orbitRadius, 0, Math.sin(angle) * orbitRadius);
    }

    private void startWindup(long now) {
        enter(State.WINDUP, now);
        windups++;
        locked = null;
        landed = false;
        hold();
        pose(true);
        Signals.lightClick(mite.getLocation());
    }

    private void windup(LivingEntity target, long now, int age) {
        hold();
        int lockAt = tuning.windupTicks() - tuning.lockTicks();
        if (age < lockAt) {
            if (target != null) {
                mite.lookAt(target);
            }
        } else if (locked == null) {
            locked = target != null
                    ? target.getLocation().toVector().subtract(mite.getLocation().toVector()).setY(0)
                    : mite.getLocation().getDirection().setY(0);
            if (locked.lengthSquared() < 1e-4) {
                locked = new Vector(1, 0, 0);
            }
            locked.normalize();
            Signals.lightClick(mite.getLocation());
        }
        if (locked != null) {
            Location face = mite.getLocation().setDirection(locked);
            mite.setRotation(face.getYaw(), 0);
        }
        if (now - lastFx >= 3) {
            lastFx = now;
            Signals.blockable(mite.getLocation().add(0, 0.35, 0), 4);
        }
        if (age >= tuning.windupTicks()) {
            enter(State.ACTIVE, now);
            dash();
        }
    }

    private void dash() {
        Vector push = locked.clone().multiply(tuning.lungeSpeed());
        push.setY(0.12);
        mite.setVelocity(push);
    }

    private void active(long now, int age) {
        if (age < 3 && locked != null) {
            Vector v = mite.getVelocity();
            Vector push = locked.clone().multiply(tuning.lungeSpeed());
            mite.setVelocity(new Vector(push.getX(), v.getY(), push.getZ()));
        }
        if (!landed) {
            var box = mite.getBoundingBox().expand(0.3);
            for (Player player : mite.getLocation().getNearbyPlayers(2.5)) {
                if (player.getGameMode() == GameMode.SPECTATOR || player.getGameMode() == GameMode.CREATIVE) {
                    continue;
                }
                if (box.overlaps(player.getBoundingBox())) {
                    CombatDamage.hit(mite, mite, player, tuning.damage(), true);
                    landed = true;
                    break;
                }
            }
        }
        if (age >= tuning.activeTicks()) {
            releaseToken();
            pose(false);
            enter(State.RECOVERY, now);
        }
    }

    /** Poise broke (or a parry): drop the attack, reel for the stagger window. */
    public void stagger() {
        releaseToken();
        locked = null;
        pose(false);
        enter(State.STAGGER, Bukkit.getCurrentTick());
        hold();
        Signals.stagger(mite.getLocation().add(0, 0.3, 0));
    }

    /** Free the token and clear visuals; called when the Shardling leaves the world. */
    void forget() {
        releaseToken();
    }

    private void releaseToken() {
        tokens.release(mite.getUniqueId());
        tokenTarget = null;
    }

    private void hold() {
        mite.getPathfinder().stopPathfinding();
    }

    private void enter(State next, long now) {
        state = next;
        stateStart = now;
    }

    private void pose(boolean crouch) {
        if (!shard.isValid()) {
            return;
        }
        shard.setInterpolationDelay(0);
        shard.setInterpolationDuration(3);
        shard.setTransformation(crouch ? crouchPose() : restPose());
        shard.setGlowing(crouch);
        shard.setGlowColorOverride(crouch ? Color.WHITE : null);
        shard.setBrightness(crouch ? new Display.Brightness(15, 15) : null);
    }

    private static double horizontal(Location a, Location b) {
        double dx = a.getX() - b.getX();
        double dz = a.getZ() - b.getZ();
        return Math.sqrt(dx * dx + dz * dz);
    }
}
