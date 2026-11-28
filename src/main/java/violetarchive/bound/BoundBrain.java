package violetarchive.bound;

import com.destroystokyo.paper.entity.ai.Goal;
import com.destroystokyo.paper.entity.ai.GoalKey;
import com.destroystokyo.paper.entity.ai.GoalType;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import violetarchive.combat.Poise;
import violetarchive.core.Ticks;

/**
 * Shared part of the Custodian and Scribe brains: one MobGoals goal holding
 * the MOVE/LOOK/JUMP slots, its own target choice (vanilla targeting goals
 * are removed with the rest), the leash to {@code violetarchive:home}, poise
 * and test hooks. Timing uses the server tick passed to {@link #step}, so the
 * self test can drive a brain with a simulated clock and the brain stays
 * correct when the goal is only ticked every other tick.
 */
abstract class BoundBrain implements Goal<Mob> {
    static final GoalKey<Mob> KEY = GoalKey.of(Mob.class, new NamespacedKey("violetarchive", "bound_brain"));
    private static final int SCAN_TICKS = 10;
    private static final int HOME_PATH_TICKS = 20;

    protected final BoundService service;
    protected final Mob mob;
    protected final BoundTuning tuning;
    protected final Poise poise;
    protected int[] home;
    protected LivingEntity forced;
    protected boolean returning;
    protected long stateStart;
    long lastPlayerNear;
    int steps;
    private long lastScan = Ticks.NEVER;
    private long lastHomePath = Ticks.NEVER;

    BoundBrain(BoundService service, Mob mob, Poise poise) {
        this.service = service;
        this.mob = mob;
        this.tuning = service.tuning();
        this.poise = poise;
        this.home = readHome(mob);
        long now = Bukkit.getCurrentTick();
        this.stateStart = now;
        this.lastPlayerNear = now;
    }

    static int[] readHome(Mob mob) {
        int[] stored = mob.getPersistentDataContainer().get(BoundKeys.HOME, PersistentDataType.INTEGER_ARRAY);
        if (stored != null && stored.length >= 3) {
            return stored;
        }
        Location at = mob.getLocation();
        return new int[] {at.getBlockX(), at.getBlockY(), at.getBlockZ()};
    }

    // ---- identity and state ----

    abstract String kind();

    abstract String stateName();

    /** One brain step at server tick {@code now}. */
    abstract void step(long now);

    /** Poise broke or a parry landed: drop the current action and reel. */
    abstract void stagger(long now);

    abstract boolean staggered();

    /** Called after any damage landed (MONITOR), with the health left. */
    void onDamaged(double healthAfter, long now) {
    }

    /** Release tokens and restore borrowed visuals; the mob leaves the brain's care. */
    abstract void forget();

    abstract String describe(long now);

    /** Extra poise damage; {@link Double#POSITIVE_INFINITY} is a guaranteed stagger. */
    void poiseHit(double amount, long now) {
        if (amount == Double.POSITIVE_INFINITY || poise.damage(amount)) {
            stagger(now);
        }
    }

    Mob mob() {
        return mob;
    }

    Poise poise() {
        return poise;
    }

    int[] home() {
        return home.clone();
    }

    /** Debug/self test: move the guarded point (also stored in PDC). */
    void setHome(int[] block) {
        home = block.clone();
        mob.getPersistentDataContainer().set(BoundKeys.HOME, PersistentDataType.INTEGER_ARRAY, home);
    }

    boolean returning() {
        return returning;
    }

    /** Debug/self test: fight this entity instead of choosing a player. */
    void forceTarget(LivingEntity entity) {
        forced = entity;
    }

    LivingEntity forcedTarget() {
        return forced;
    }

    String group() {
        return mob.getPersistentDataContainer().get(BoundKeys.GROUP, PersistentDataType.STRING);
    }

    // ---- goal ----

    @Override
    public boolean shouldActivate() {
        return mob.isValid();
    }

    @Override
    public boolean shouldStayActive() {
        return mob.isValid();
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

    // ---- targeting and leash ----

    /**
     * The target to fight this step after the leash had its say, or null.
     * While walking home the brain ignores targets until it is back.
     */
    protected LivingEntity engage(long now) {
        LivingEntity target = target(now);
        double fromHome = distanceToHome(mob.getLocation());
        if (returning) {
            if (fromHome <= Leash.HOME_RADIUS + 1) {
                returning = false;
                hold();
            } else {
                walkHome(now);
                return null;
            }
        }
        double targetFromHome = target == null ? 0 : distanceToHome(target.getLocation());
        switch (Leash.decide(fromHome, target != null, targetFromHome, tuning.leashRadius())) {
            case ENGAGE -> {
                return target;
            }
            case DROP_AND_RETURN, RETURN -> {
                dropTarget();
                returning = true;
                walkHome(now);
                return null;
            }
            default -> {
                return null;
            }
        }
    }

    protected void dropTarget() {
        forced = null;
        if (mob.getTarget() != null) {
            mob.setTarget(null);
        }
    }

    private void walkHome(long now) {
        if (now - lastHomePath < HOME_PATH_TICKS) {
            return;
        }
        lastHomePath = now;
        mob.getPathfinder().moveTo(homeLocation(), 1.0);
    }

    Location homeLocation() {
        return new Location(mob.getWorld(), home[0] + 0.5, home[1], home[2] + 0.5);
    }

    double distanceToHome(Location at) {
        if (at.getWorld() != mob.getWorld()) {
            return Double.MAX_VALUE;
        }
        double dx = at.getX() - (home[0] + 0.5);
        double dy = at.getY() - home[1];
        double dz = at.getZ() - (home[2] + 0.5);
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /** Current target without leash logic: the forced one, the stored one, or a newly seen player. */
    protected LivingEntity target(long now) {
        if (forced != null) {
            if (forced.isValid() && !forced.isDead() && forced.getWorld() == mob.getWorld()) {
                return forced;
            }
            forced = null;
        }
        LivingEntity current = mob.getTarget();
        if (current instanceof Player player && eligible(player)
                && player.getLocation().distanceSquared(mob.getLocation()) <= tuning.dropRange() * tuning.dropRange()) {
            return player;
        }
        if (current != null) {
            mob.setTarget(null);
        }
        if (now - lastScan < SCAN_TICKS) {
            return null;
        }
        lastScan = now;
        Player best = null;
        double bestDist = Double.MAX_VALUE;
        for (Player player : mob.getLocation().getNearbyPlayers(tuning.aggroRange())) {
            if (!eligible(player) || !mob.hasLineOfSight(player)) {
                continue;
            }
            double d = player.getLocation().distanceSquared(mob.getLocation());
            if (d < bestDist) {
                bestDist = d;
                best = player;
            }
        }
        if (best != null) {
            mob.setTarget(best);
        }
        return best;
    }

    /** The current target without scanning (for helpers that must not change state). */
    LivingEntity currentTarget() {
        if (forced != null && forced.isValid()) {
            return forced;
        }
        return mob.getTarget();
    }

    static boolean eligible(Player player) {
        return player.isValid() && !player.isDead()
                && (player.getGameMode() == GameMode.SURVIVAL || player.getGameMode() == GameMode.ADVENTURE);
    }

    /** Everything an attack of this brain may hit: survival players nearby, plus the forced test target. */
    protected List<LivingEntity> victims(double radius) {
        List<LivingEntity> out = new ArrayList<>();
        for (Player player : mob.getLocation().getNearbyPlayers(radius)) {
            if (eligible(player)) {
                out.add(player);
            }
        }
        if (forced != null && forced.isValid() && forced.getWorld() == mob.getWorld()) {
            out.add(forced);
        }
        return out;
    }

    // ---- small helpers ----

    protected void hold() {
        mob.getPathfinder().stopPathfinding();
    }

    /** Turn body and head to face {@code target} now (works without the mob ticking). */
    protected void face(LivingEntity target) {
        Location from = mob.getLocation();
        Location to = target.getLocation();
        turn(mob, GuardArc.yawTowards(to.getX() - from.getX(), to.getZ() - from.getZ()));
    }

    /**
     * Where the body faces. {@code getLocation().getYaw()} of a living entity is its HEAD yaw,
     * which drifts on its own (left over from vanilla look goals, or looking at a target), so the
     * guard arc, attack shapes and telegraphs all use the body.
     */
    float yaw() {
        return mob.getBodyYaw();
    }

    /** Turn body and head to {@code yaw} now. */
    static void turn(LivingEntity entity, float yaw) {
        entity.setRotation(yaw, 0);
        entity.setBodyYaw(yaw);
    }

    static double horizontal(Location a, Location b) {
        double dx = a.getX() - b.getX();
        double dz = a.getZ() - b.getZ();
        return Math.sqrt(dx * dx + dz * dz);
    }

    static String pos(Location at) {
        return at.getBlockX() + " " + at.getBlockY() + " " + at.getBlockZ();
    }

    protected String targetName() {
        LivingEntity t = currentTarget();
        return t == null ? "-" : t.getName();
    }
}
