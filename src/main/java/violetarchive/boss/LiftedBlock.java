package violetarchive.boss;

import java.util.concurrent.ThreadLocalRandom;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.LivingEntity;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;
import violetarchive.combat.CombatDamage;
import violetarchive.core.Transients;
import violetarchive.fx.Signals;

/**
 * One block the Watcher has torn out of the ground. Its life:
 * <ol>
 *   <li>rising: the real block becomes air (journaled first), a block display
 *       rises and shakes, white dust and a rising chime say "blockable,
 *       coming";</li>
 *   <li>locked: {@code aimLock} ticks before release the aim point freezes on
 *       the target and a white aim line plus a high ring show the path;</li>
 *   <li>flying: a straight line at a fixed speed; a solid block or a target's
 *       bounding box stops it;</li>
 *   <li>done: it bursts into block particles and the real block is restored
 *       in its hole (or dropped as an item if the hole was filled).</li>
 * </ol>
 * An {@link Interaction} hitbox rides with it so a melee hit shatters it.
 */
final class LiftedBlock {
    private final Block hole;
    private final BlockData data;
    private final long liftedAt;
    private final long lockAt;
    private final long releaseAt;
    private final Vector base;
    private BlockDisplay display;
    private Interaction hitbox;
    private Vector center;
    private Vector aim;
    private StraightFlight flight;
    private boolean finished;

    private LiftedBlock(Block hole, BlockData data, long liftedAt, long lockAt, long releaseAt) {
        this.hole = hole;
        this.data = data;
        this.liftedAt = liftedAt;
        this.lockAt = lockAt;
        this.releaseAt = releaseAt;
        this.base = hole.getLocation().toVector().add(new Vector(0.5, 0.5, 0.5));
        this.center = base.clone();
    }

    /** Journals and removes the real block, spawns the display and hitbox. */
    static LiftedBlock lift(Block hole, long now, long releaseAt, int aimLock) {
        BlockData data = hole.getBlockData().clone();
        BlockJournal.record(hole, data);
        hole.setType(Material.AIR, false);
        LiftedBlock lifted = new LiftedBlock(hole, data, now, releaseAt - aimLock, releaseAt);
        World world = hole.getWorld();
        Location at = lifted.location();
        lifted.display = world.spawn(at, BlockDisplay.class, d -> {
            d.setBlock(data);
            d.setTransformation(offset(0, 0));
            d.setTeleportDuration(1);
            Transients.tag(d);
        });
        lifted.hitbox = world.spawn(at.clone().subtract(0, 0.55, 0), Interaction.class, i -> {
            i.setInteractionWidth(1.1f);
            i.setInteractionHeight(1.1f);
            i.setResponsive(true);
            Transients.tag(i);
        });
        world.playSound(at, data.getSoundGroup().getBreakSound(), SoundCategory.HOSTILE, 0.8f, 0.8f);
        world.spawnParticle(Particle.BLOCK, at, 12, 0.3, 0.3, 0.3, 0.05, data);
        return lifted;
    }

    private static Transformation offset(float jx, float jz) {
        return new Transformation(new Vector3f(-0.5f + jx, -0.5f, -0.5f + jz), new AxisAngle4f(),
                new Vector3f(1f), new AxisAngle4f());
    }

    Block hole() {
        return hole;
    }

    BlockData data() {
        return data;
    }

    Interaction hitbox() {
        return hitbox;
    }

    BlockDisplay display() {
        return display;
    }

    Vector center() {
        return center.clone();
    }

    boolean released() {
        return flight != null;
    }

    boolean finished() {
        return finished;
    }

    long releaseAt() {
        return releaseAt;
    }

    Location location() {
        return new Location(hole.getWorld(), center.getX(), center.getY(), center.getZ());
    }

    /** Advances one tick. Returns true once the block is back in its hole. */
    boolean tick(Encounter encounter, long now) {
        if (finished) {
            return true;
        }
        if (display == null || !display.isValid()) {
            finish(false);
            return true;
        }
        WatcherConfig.Hurl cfg = encounter.config().hurl();
        if (flight == null) {
            hold(encounter, cfg, now);
            if (now >= releaseAt) {
                if (aim == null) {
                    finish(true);
                    return true;
                }
                flight = new StraightFlight(center, aim, cfg.speed(), cfg.maxRange());
                encounter.orbit().release(this);
                hole.getWorld().playSound(location(), org.bukkit.Sound.ENTITY_SHULKER_SHOOT, SoundCategory.HOSTILE, 1f, 0.7f);
            }
            return finished;
        }
        fly(encounter, cfg);
        return finished;
    }

    private void hold(Encounter encounter, WatcherConfig.Hurl cfg, long now) {
        long lifeTicks = Math.max(1, releaseAt - liftedAt);
        double rise = Math.min(cfg.riseHeight(), (now - liftedAt) * cfg.riseHeight() / Math.min(10.0, lifeTicks));
        center = base.clone().add(new Vector(0, rise, 0));
        move();
        Location at = location();
        if ((now - liftedAt) % 2 == 0) {
            ThreadLocalRandom r = ThreadLocalRandom.current();
            display.setInterpolationDelay(0);
            display.setInterpolationDuration(2);
            float amp = now < lockAt ? 0.07f : 0.03f;
            display.setTransformation(offset((float) r.nextDouble(-amp, amp), (float) r.nextDouble(-amp, amp)));
        }
        if (now < lockAt) {
            if ((now - liftedAt) % 3 == 0) {
                Signals.blockable(at, 4);
            }
            if ((now - liftedAt) % 4 == 0) {
                Signals.charge(at, (now - liftedAt) / (float) lifeTicks);
            }
            return;
        }
        if (now == lockAt || aim == null) {
            LivingEntity target = encounter.nearestTarget(at, cfg.targetRange() + cfg.maxRange());
            if (target == null) {
                return;
            }
            aim = target.getLocation().toVector().add(new Vector(0, target.getHeight() * 0.5, 0));
            Signals.projectileRing(at);
        }
        if ((now - lockAt) % 2 == 0) {
            Signals.line(at, new Location(hole.getWorld(), aim.getX(), aim.getY(), aim.getZ()), Signals.PALE, 0.5);
        }
    }

    private void fly(Encounter encounter, WatcherConfig.Hurl cfg) {
        World world = hole.getWorld();
        Vector from = flight.position();
        double len = flight.nextStepLength();
        Vector dir = flight.direction();
        Vector to = flight.peekNext();
        RayTraceResult wall = world.rayTraceBlocks(location(), dir, len + 0.3, FluidCollisionMode.NEVER, true);
        LivingEntity victim = null;
        double best = Double.MAX_VALUE;
        for (LivingEntity target : encounter.targets()) {
            if (StraightFlight.sweptHit(target.getBoundingBox(), from, to, cfg.hitMargin())) {
                double d = target.getLocation().toVector().distanceSquared(from);
                if (d < best) {
                    best = d;
                    victim = target;
                }
            }
        }
        double wallDist = wall == null ? Double.MAX_VALUE : wall.getHitPosition().distanceSquared(from);
        if (victim != null && best <= wallDist + 1) {
            CombatDamage.hitFrom(encounter.watcher(), location(), victim, cfg.damage(), true);
            finish(true);
            return;
        }
        if (wall != null) {
            center = wall.getHitPosition().subtract(dir.clone().multiply(0.3));
            finish(true);
            return;
        }
        flight.advance();
        center = flight.position();
        move();
        if (flight.spent()) {
            finish(true);
        }
    }

    private void move() {
        Location at = location();
        display.teleport(at);
        if (hitbox != null && hitbox.isValid()) {
            hitbox.teleport(at.clone().subtract(0, 0.55, 0));
        }
    }

    /** Bursts into particles here and puts the real block back. */
    void finish(boolean effects) {
        if (finished) {
            return;
        }
        finished = true;
        Location at = location();
        if (effects) {
            World world = hole.getWorld();
            world.spawnParticle(Particle.BLOCK, at, 28, 0.35, 0.35, 0.35, 0.1, data);
            world.playSound(at, data.getSoundGroup().getBreakSound(), SoundCategory.HOSTILE, 1f, 0.9f);
            world.spawnParticle(Particle.BLOCK, hole.getLocation().add(0.5, 1.0, 0.5), 10, 0.3, 0.05, 0.3, 0.02, data);
            world.playSound(hole.getLocation().add(0.5, 0.5, 0.5), data.getSoundGroup().getPlaceSound(),
                    SoundCategory.BLOCKS, 0.6f, 0.8f);
        }
        removeEntities();
        BlockJournal.restore(hole, data);
    }

    /** Crash simulation (debug only): entities vanish, the hole stays empty, the journal entry stays. */
    void abandon() {
        finished = true;
        removeEntities();
    }

    private void removeEntities() {
        Transients.remove(display);
        Transients.remove(hitbox);
        display = null;
        hitbox = null;
    }
}
