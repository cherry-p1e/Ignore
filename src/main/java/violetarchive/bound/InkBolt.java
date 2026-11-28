package violetarchive.bound;

import java.util.ArrayList;
import java.util.List;
import org.bukkit.Color;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Evoker;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;
import violetarchive.combat.CombatDamage;
import violetarchive.core.Transients;
import violetarchive.fx.Signals;

/**
 * The Scribe's Ink Bolt: a glowing ink sac (item display) with a small
 * interaction hitbox, flying 0.35 blocks per tick and turning at most 4
 * degrees per tick toward its target, so a strafing player gets away. It
 * stops on blocks. A hit deals blockable damage from the orb's position (a
 * shield facing the orb holds) plus Slowness I. Hitting the orb in melee, or
 * parrying its damage with the Watcher's Blade, sends it back; when it
 * reaches its Scribe the Scribe staggers. Both entities are transients.
 */
final class InkBolt {
    private static final double HIT_MARGIN = 0.25;
    private static final Color INK = Color.fromRGB(0x7A3FB5);

    /** The bolt whose damage is being applied right now (lets a parry reflect it). */
    static InkBolt applying;

    private final BoundService service;
    private final ScribeBrain owner;
    private final ItemDisplay orb;
    private final Interaction hitbox;
    private final BoundTuning.Scribe t;
    private Location pos;
    private double[] dir;
    private LivingEntity target;
    private boolean reflected;
    private LivingEntity reflector;
    private boolean done;
    private int age;
    /** Largest turn made in one step (degrees), for the self test. */
    double maxTurn;
    /** Distance moved by the last step, for the self test. */
    double lastStep;
    /** How the bolt ended: "", "hit", "block", "expired", "staggered", "owner". */
    String outcome = "";

    InkBolt(BoundService service, ScribeBrain owner, Location from, Vector direction, LivingEntity target) {
        this.service = service;
        this.owner = owner;
        this.t = service.tuning().scribe();
        this.pos = from.clone();
        this.dir = Steering.unit(direction.getX(), direction.getY(), direction.getZ());
        this.target = target;
        World w = from.getWorld();
        Location at = from.clone();
        at.setYaw(0);
        at.setPitch(0);
        this.orb = w.spawn(at, ItemDisplay.class, d -> {
            d.setItemStack(new ItemStack(Material.INK_SAC));
            d.setBillboard(Display.Billboard.CENTER);
            d.setBrightness(new Display.Brightness(15, 15));
            d.setGlowing(true);
            d.setGlowColorOverride(INK);
            d.setTeleportDuration(1);
            d.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f(), new Vector3f(0.55f),
                    new AxisAngle4f()));
            Transients.tag(d);
        });
        this.hitbox = w.spawn(at.clone().add(0, -0.35, 0), Interaction.class, i -> {
            i.setInteractionWidth(0.7f);
            i.setInteractionHeight(0.7f);
            i.setResponsive(true);
            Transients.tag(i);
        });
    }

    ScribeBrain owner() {
        return owner;
    }

    ItemDisplay orb() {
        return orb;
    }

    Interaction hitbox() {
        return hitbox;
    }

    Location position() {
        return pos.clone();
    }

    boolean done() {
        return done;
    }

    boolean reflected() {
        return reflected;
    }

    double[] direction() {
        return dir.clone();
    }

    int age() {
        return age;
    }

    /** One flight step. Returns false once the bolt is finished. */
    boolean step() {
        if (done) {
            return false;
        }
        age++;
        Evoker scribe = owner.evoker();
        if (!reflected && !scribe.isValid()) {
            fizzle("owner");
            return false;
        }
        if (age > t.boltLifeTicks() || !orb.isValid()) {
            fizzle("expired");
            return false;
        }
        if (target != null && target.isValid() && target.getWorld() == pos.getWorld()) {
            Location aim = ScribeBrain.aimPoint(target);
            double[] desired = Steering.unit(aim.getX() - pos.getX(), aim.getY() - pos.getY(), aim.getZ() - pos.getZ());
            double[] next = Steering.turn(dir, desired, reflected ? 12 : t.boltTurn());
            maxTurn = Math.max(maxTurn, Steering.angle(dir, next));
            dir = next;
        }
        double speed = reflected ? t.boltReflectSpeed() : t.boltSpeed();
        Vector move = new Vector(dir[0], dir[1], dir[2]).multiply(speed);
        RayTraceResult wall = pos.getWorld().rayTraceBlocks(pos, move.clone().normalize(), speed,
                FluidCollisionMode.NEVER, true);
        Location next = pos.clone().add(move);
        LivingEntity victim = sweep(pos, next);
        if (victim != null) {
            pos = next;
            impact(victim);
            return !done;
        }
        if (wall != null && wall.getHitBlock() != null) {
            pos = wall.getHitPosition().toLocation(pos.getWorld());
            fizzle("block");
            return false;
        }
        lastStep = next.distance(pos);
        pos = next;
        orb.teleport(pos);
        hitbox.teleport(pos.clone().add(0, -0.35, 0));
        if (age % 2 == 0) {
            Signals.arcane(pos, 2);
        }
        return true;
    }

    /** First living thing the orb's step passes through. */
    private LivingEntity sweep(Location from, Location to) {
        BoundingBox path = BoundingBox.of(from, to).expand(HIT_MARGIN);
        if (reflected) {
            Evoker scribe = owner.evoker();
            return scribe.isValid() && scribe.getWorld() == from.getWorld()
                    && path.overlaps(scribe.getBoundingBox()) ? scribe : null;
        }
        List<LivingEntity> candidates = new ArrayList<>();
        for (Player player : from.getNearbyPlayers(3)) {
            if (BoundBrain.eligible(player)) {
                candidates.add(player);
            }
        }
        LivingEntity test = owner.forcedTarget();
        if (test != null && test.isValid()) {
            candidates.add(test);
        }
        for (LivingEntity e : candidates) {
            if (e.getWorld() == from.getWorld() && path.overlaps(e.getBoundingBox())) {
                return e;
            }
        }
        return null;
    }

    private void impact(LivingEntity victim) {
        if (reflected) {
            Evoker scribe = owner.evoker();
            outcome = "staggered";
            done = true;
            service.boltFinished(this);
            remove();
            Signals.arcane(pos, 12);
            scribe.getWorld().playSound(pos, Sound.BLOCK_AMETHYST_CLUSTER_BREAK, SoundCategory.HOSTILE, 1f, 1.2f);
            owner.stagger(service.now());
            if (t.boltReflectDamage() > 0) {
                if (reflector != null && reflector.isValid()) {
                    scribe.damage(t.boltReflectDamage(), reflector);
                } else {
                    scribe.damage(t.boltReflectDamage());
                }
            }
            return;
        }
        boolean shielded = victim instanceof Player player && CombatDamage.shieldFaces(player, pos);
        applying = this;
        try {
            CombatDamage.hitFrom(owner.evoker(), pos, victim, t.boltDamage(), true);
        } finally {
            applying = null;
        }
        if (reflected) {
            // A parry turned it round while the damage was applied: keep flying back.
            return;
        }
        if (!shielded && t.boltSlownessTicks() > 0) {
            victim.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, t.boltSlownessTicks(), 0));
        }
        Signals.arcane(pos, 8);
        pos.getWorld().playSound(pos, Sound.ENTITY_SQUID_SQUIRT, SoundCategory.HOSTILE, 0.9f, 1.4f);
        outcome = "hit";
        finish();
    }

    /**
     * Send the bolt back at its Scribe. {@code by} is credited for the damage
     * (null in the self test). The ranged token is freed at once: the bolt is
     * no longer a threat to the player.
     */
    void reflect(LivingEntity by) {
        if (done || reflected) {
            return;
        }
        reflected = true;
        reflector = by;
        target = owner.evoker();
        age = 0;
        double[] back = Steering.unit(-dir[0], -dir[1], -dir[2]);
        if (target.isValid()) {
            Location aim = ScribeBrain.aimPoint(target);
            back = Steering.unit(aim.getX() - pos.getX(), aim.getY() - pos.getY(), aim.getZ() - pos.getZ());
        }
        dir = back;
        service.ranged().release(owner.evoker().getUniqueId());
        orb.setGlowColorOverride(Color.WHITE);
        World w = pos.getWorld();
        w.playSound(pos, Sound.ITEM_SHIELD_BLOCK, SoundCategory.PLAYERS, 1f, 1.4f);
        w.playSound(pos, Sound.BLOCK_AMETHYST_BLOCK_HIT, SoundCategory.PLAYERS, 1.2f, 1.8f);
        Signals.arcane(pos, 6);
    }

    void fizzle(String why) {
        if (done) {
            return;
        }
        outcome = why;
        Signals.refuse(pos);
        finish();
    }

    private void finish() {
        done = true;
        service.boltFinished(this);
        remove();
    }

    void remove() {
        done = true;
        Transients.remove(orb);
        Transients.remove(hitbox);
    }

    boolean owns(Entity entity) {
        return entity != null && (entity.equals(hitbox) || entity.equals(orb));
    }
}
