package violetarchive.world.sentry;

import java.util.UUID;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Shulker;
import org.bukkit.entity.ShulkerBullet;
import org.bukkit.persistence.PersistentDataType;
import violetarchive.combat.Poise;
import violetarchive.combat.TokenCoordinator;
import violetarchive.fx.Signals;
import violetarchive.world.WorldKeys;

/**
 * The Archive Sentry's fight, driven by the world module's ticker (so it works
 * even while the shulker's own AI is idle).
 *
 * <p>IDLE (shell shut, armoured) → TELEGRAPH (20 ticks: shell opens, purple aim
 * line, high ring then a rising chime; the aim point freezes 6 ticks before
 * release) → one homing bullet if the target is still in sight, otherwise the
 * shot fizzles → WINDOW (30 ticks, shell open: punish it) → IDLE. A reflected
 * bullet forces EXPOSED (open, extra damage) or, if poise breaks, STAGGER.
 */
public final class SentryBrain {
    public enum State { IDLE, TELEGRAPH, WINDOW, EXPOSED, STAGGER }

    private final Shulker shulker;
    private final int[] home;
    private final SentryTuning tuning;
    private final TokenCoordinator ranged;
    private final Poise poise;
    private State state = State.IDLE;
    private long stateStart;
    private long nextShotAt;
    private LivingEntity target;
    private LivingEntity forcedTarget;
    private Location lockedAim;
    private ShulkerBullet bullet;
    private boolean tokenHeld;
    private int shots;

    SentryBrain(Shulker shulker, int[] home, SentryTuning tuning, TokenCoordinator ranged, long now) {
        this.shulker = shulker;
        this.home = home;
        this.tuning = tuning;
        this.ranged = ranged;
        this.poise = new Poise(tuning.poise(), tuning.poiseRegenDelay(), tuning.poiseRegen());
        this.stateStart = now;
        this.nextShotAt = now + tuning.cooldownTicks();
    }

    public Shulker shulker() {
        return shulker;
    }

    public int[] home() {
        return home.clone();
    }

    public State state() {
        return state;
    }

    public Poise poise() {
        return poise;
    }

    public ShulkerBullet bullet() {
        return bulletInAir() ? bullet : null;
    }

    public int shots() {
        return shots;
    }

    public boolean holdsToken() {
        return tokenHeld;
    }

    /** EXPOSED and STAGGER take extra damage. */
    public boolean vulnerable() {
        return state == State.EXPOSED || state == State.STAGGER;
    }

    /** Debug/self-test: aim at this entity instead of looking for players. */
    public void forceTarget(LivingEntity entity) {
        forcedTarget = entity;
    }

    /** A vanilla shot was cancelled: start our telegraph as soon as we are idle. */
    public void requestShot(long now) {
        if (state == State.IDLE) {
            nextShotAt = Math.min(nextShotAt, now);
        }
    }

    public void tick(long now) {
        poise.tick();
        int age = (int) (now - stateStart);
        if (tokenHeld && state != State.TELEGRAPH && !bulletInAir()) {
            releaseToken();
        }
        switch (state) {
            case IDLE -> {
                if (now >= nextShotAt && !bulletInAir()) {
                    LivingEntity pick = pickTarget();
                    if (pick != null && ranged.tryAcquire(pick.getUniqueId(), shulker.getUniqueId(), now)) {
                        tokenHeld = true;
                        target = pick;
                        lockedAim = null;
                        enter(State.TELEGRAPH, now);
                        shulker.setPeek(1f);
                        Signals.projectileRing(muzzle());
                    }
                }
            }
            case TELEGRAPH -> telegraph(now, age);
            case WINDOW -> {
                if (age >= tuning.windowTicks()) {
                    rest(now);
                }
            }
            case EXPOSED -> {
                if (age % 5 == 0) {
                    Signals.arcane(muzzle(), 3);
                }
                if (age >= tuning.exposedTicks()) {
                    rest(now);
                }
            }
            case STAGGER -> {
                if (age % 6 == 0) {
                    shulker.getWorld().spawnParticle(Particle.CRIT, muzzle(), 6, 0.3, 0.3, 0.3, 0.1);
                }
                if (age >= tuning.staggerTicks()) {
                    poise.reset();
                    rest(now);
                }
            }
        }
    }

    private void telegraph(long now, int age) {
        if (!validTarget(target, tuning.range() * 1.25)) {
            Signals.refuse(muzzle());
            releaseToken();
            rest(now);
            return;
        }
        Location from = muzzle();
        Location aim;
        if (age < tuning.telegraphTicks() - tuning.lockTicks()) {
            aim = target.getEyeLocation();
        } else {
            if (lockedAim == null) {
                lockedAim = target.getEyeLocation();
            }
            aim = lockedAim;
        }
        if (age % 2 == 0) {
            Signals.line(from, aim, Signals.VIOLET, 0.4);
        }
        if (age % 4 == 0 && age > 0) {
            Signals.charge(from, age / (float) tuning.telegraphTicks());
        }
        if (age >= tuning.telegraphTicks()) {
            fire(now);
        }
    }

    private void fire(long now) {
        Location from = muzzle();
        if (!shulker.hasLineOfSight(target)) {
            Signals.refuse(from);
            releaseToken();
        } else {
            LivingEntity aimAt = target;
            bullet = shulker.launchProjectile(ShulkerBullet.class, null, b -> {
                b.getPersistentDataContainer().set(WorldKeys.SENTRY_BOLT, PersistentDataType.BYTE, (byte) 1);
                b.setTarget(aimAt);
            });
            if (bullet.isValid()) {
                shots++;
                Signals.arcane(from, 8);
                shulker.getWorld().playSound(from, Sound.ENTITY_SHULKER_SHOOT, SoundCategory.HOSTILE, 1.5f, 1.2f);
            } else {
                bullet = null;
                releaseToken();
            }
        }
        enter(State.WINDOW, now);
    }

    /** A reflected bullet struck the shell: poise damage, then EXPOSED or STAGGER. */
    public void reflectedHit(long now) {
        if (poise.damage(tuning.reflectPoise())) {
            stagger(now);
        } else {
            expose(now);
        }
    }

    /** A normal hit's poise damage. Returns true if it broke poise. */
    public boolean poiseHit(double amount, long now) {
        if (poise.damage(amount)) {
            stagger(now);
            return true;
        }
        return false;
    }

    public void expose(long now) {
        abortShot();
        enter(State.EXPOSED, now);
        shulker.setPeek(1f);
        Location at = muzzle();
        Signals.arcane(at, 10);
        shulker.getWorld().playSound(at, Sound.BLOCK_AMETHYST_BLOCK_BREAK, SoundCategory.HOSTILE, 1.2f, 0.8f);
    }

    public void stagger(long now) {
        abortShot();
        enter(State.STAGGER, now);
        shulker.setPeek(1f);
        Signals.stagger(muzzle());
    }

    private void abortShot() {
        if (state == State.TELEGRAPH) {
            releaseToken();
        }
        lockedAim = null;
    }

    private void rest(long now) {
        enter(State.IDLE, now);
        shulker.setPeek(0f);
        nextShotAt = now + tuning.cooldownTicks();
        target = null;
    }

    private void enter(State next, long now) {
        state = next;
        stateStart = now;
    }

    private void releaseToken() {
        if (tokenHeld) {
            ranged.release(shulker.getUniqueId());
            tokenHeld = false;
        }
    }

    void forget() {
        ranged.release(shulker.getUniqueId());
        tokenHeld = false;
    }

    private boolean bulletInAir() {
        return bullet != null && bullet.isValid();
    }

    private LivingEntity pickTarget() {
        double range = tuning.range();
        if (forcedTarget != null) {
            return validTarget(forcedTarget, range) ? forcedTarget : null;
        }
        if (shulker.getTarget() instanceof Player p && validTarget(p, range) && shulker.hasLineOfSight(p)) {
            return p;
        }
        Player best = null;
        double bestDist = Double.MAX_VALUE;
        for (Player p : shulker.getLocation().getNearbyPlayers(range)) {
            if (!validTarget(p, range) || !shulker.hasLineOfSight(p)) {
                continue;
            }
            double d = p.getLocation().distanceSquared(shulker.getLocation());
            if (d < bestDist) {
                bestDist = d;
                best = p;
            }
        }
        return best;
    }

    private boolean validTarget(LivingEntity entity, double range) {
        if (entity == null || !entity.isValid() || entity.getWorld() != shulker.getWorld()) {
            return false;
        }
        if (entity instanceof Player p
                && (p.getGameMode() == GameMode.CREATIVE || p.getGameMode() == GameMode.SPECTATOR)) {
            return false;
        }
        return entity.getLocation().distanceSquared(shulker.getLocation()) <= range * range;
    }

    /** Centre of the shell, nudged away from the block it clings to. */
    Location muzzle() {
        BlockFace face = shulker.getAttachedFace();
        Location at = shulker.getLocation().add(0, 0.5, 0);
        if (face != null) {
            at.subtract(face.getModX() * 0.3, face.getModY() * 0.3, face.getModZ() * 0.3);
        }
        return at;
    }

    public String describe(long now) {
        UUID id = target == null ? null : target.getUniqueId();
        return "sentry " + state + " for " + (now - stateStart) + "t"
                + " poise " + Math.round(poise.fraction() * tuning.poise()) + "/" + Math.round(tuning.poise())
                + " peek " + Math.round(shulker.getPeek() * 100) + "%"
                + " token " + tokenHeld
                + " bullet " + bulletInAir()
                + " shots " + shots
                + " target " + (id == null ? "-" : id.toString().substring(0, 8))
                + " home " + home[0] + "," + home[1] + "," + home[2];
    }
}
