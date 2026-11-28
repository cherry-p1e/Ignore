package violetarchive.boss;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Shulker;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;
import violetarchive.core.Transients;

/**
 * The four amethyst shards circling the Watcher: its visible ammunition.
 * A shard flies to a block being lifted and rides on it until the throw; a
 * stagger knocks one shard to the ground (it regrows on reset); during the
 * Prism Wave wind-up the shards sink and line up around the seat; on death
 * they collapse into the shell. Purely visual, all entities via
 * {@link Transients}.
 */
final class Orbit {
    enum Mode { ORBIT, BOUND, FALLEN }

    private static final int PERIOD = 80;
    private static final double RADIUS = 1.1;
    private final Shulker owner;
    private final ItemDisplay[] shards;
    private final Mode[] modes;
    private final LiftedBlock[] bound;
    private boolean aligned;

    Orbit(Shulker owner, int count) {
        this.owner = owner;
        this.shards = new ItemDisplay[count];
        this.modes = new Mode[count];
        this.bound = new LiftedBlock[count];
        java.util.Arrays.fill(modes, Mode.ORBIT);
    }

    boolean spawned() {
        return shards[0] != null && shards[0].isValid();
    }

    void spawn() {
        if (spawned()) {
            return;
        }
        World world = owner.getWorld();
        for (int i = 0; i < shards.length; i++) {
            Location at = orbitPoint(i, 0);
            shards[i] = world.spawn(at, ItemDisplay.class, d -> {
                d.setItemStack(new ItemStack(Material.AMETHYST_SHARD));
                d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
                d.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f(),
                        new Vector3f(0.45f), new AxisAngle4f()));
                d.setBrightness(new Display.Brightness(12, 15));
                d.setBillboard(Display.Billboard.VERTICAL);
                d.setTeleportDuration(2);
                Transients.tag(d);
            });
            if (modes[i] == Mode.FALLEN) {
                shards[i].teleport(groundPoint(i));
            }
        }
    }

    void remove() {
        for (int i = 0; i < shards.length; i++) {
            Transients.remove(shards[i]);
            shards[i] = null;
            if (modes[i] == Mode.BOUND) {
                modes[i] = Mode.ORBIT;
                bound[i] = null;
            }
        }
        aligned = false;
    }

    void setAligned(boolean aligned) {
        this.aligned = aligned;
    }

    int fallen() {
        int n = 0;
        for (Mode m : modes) {
            if (m == Mode.FALLEN) {
                n++;
            }
        }
        return n;
    }

    /** Sends a free shard to ride on a lifted block. Returns false if none is free (cosmetic only). */
    boolean bind(LiftedBlock block) {
        for (int i = 0; i < shards.length; i++) {
            if (modes[i] == Mode.ORBIT) {
                modes[i] = Mode.BOUND;
                bound[i] = block;
                return true;
            }
        }
        return false;
    }

    void release(LiftedBlock block) {
        for (int i = 0; i < shards.length; i++) {
            if (bound[i] == block) {
                bound[i] = null;
                modes[i] = Mode.ORBIT;
            }
        }
    }

    /** Stagger: one orbiting shard drops to the ground and stays there until reset. */
    void knockDown() {
        for (int i = 0; i < shards.length; i++) {
            if (modes[i] == Mode.ORBIT) {
                modes[i] = Mode.FALLEN;
                if (shards[i] != null && shards[i].isValid()) {
                    shards[i].setTeleportDuration(6);
                    shards[i].teleport(groundPoint(i));
                    owner.getWorld().playSound(shards[i].getLocation(), Sound.BLOCK_AMETHYST_CLUSTER_FALL,
                            SoundCategory.HOSTILE, 1f, 0.9f);
                }
                return;
            }
        }
    }

    /** Reset: fallen shards float back up. */
    void regrow() {
        for (int i = 0; i < shards.length; i++) {
            if (modes[i] == Mode.FALLEN) {
                modes[i] = Mode.ORBIT;
            }
        }
    }

    /** Death: every shard flies into the body; the caller removes them a few ticks later. */
    void collapse() {
        Location core = owner.getLocation().add(0, 0.5, 0);
        for (ItemDisplay d : shards) {
            if (d != null && d.isValid()) {
                d.setTeleportDuration(6);
                d.teleport(core);
            }
        }
    }

    ItemDisplay[] entities() {
        return shards;
    }

    void tick(long age) {
        if (!spawned() || age % 2 != 0) {
            return;
        }
        for (int i = 0; i < shards.length; i++) {
            ItemDisplay d = shards[i];
            if (d == null || !d.isValid() || modes[i] == Mode.FALLEN) {
                continue;
            }
            Location to;
            if (modes[i] == Mode.BOUND && bound[i] != null) {
                Vector c = bound[i].center();
                to = new Location(owner.getWorld(), c.getX(), c.getY() + 0.75, c.getZ());
            } else if (aligned) {
                double a = Math.PI * 2 * i / shards.length;
                to = owner.getLocation().add(Math.cos(a) * 1.4, 0.25, Math.sin(a) * 1.4);
            } else {
                to = orbitPoint(i, age);
            }
            d.setTeleportDuration(2);
            d.teleport(to);
        }
    }

    private Location orbitPoint(int i, long age) {
        double a = Math.PI * 2 * (i / (double) shards.length + (age % PERIOD) / (double) PERIOD);
        return owner.getLocation().add(Math.cos(a) * RADIUS, 0.6, Math.sin(a) * RADIUS);
    }

    private Location groundPoint(int i) {
        double a = Math.PI * 2 * i / shards.length;
        return owner.getLocation().add(Math.cos(a) * 1.3, 0.05, Math.sin(a) * 1.3);
    }
}
