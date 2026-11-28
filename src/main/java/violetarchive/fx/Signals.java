package violetarchive.fx;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;

/**
 * The one signal glossary for every Violet Archive enemy and device. Use these
 * instead of ad-hoc particles so players learn the language once:
 *
 * <ul>
 *   <li>white / gray ({@link #blockable}) on a wind-up: a shield holds it</li>
 *   <li>red ({@link #unblockable}): the shield will not hold, get out of the shape</li>
 *   <li>purple ({@link #arcane}): archive magic, projectiles, teleports</li>
 *   <li>green ({@link #mend}): healing or support</li>
 *   <li>block dust underfoot ({@link #groundCrack}): an area hit from the ground</li>
 *   <li>low hum ({@link #heavyHum}): heavy hit coming, step away</li>
 *   <li>short click ({@link #lightClick}): normal hit, hold the shield</li>
 *   <li>high ring ({@link #projectileRing}): a projectile is about to fly</li>
 *   <li>rising tone ({@link #charge}): a charge; higher = closer to release</li>
 *   <li>amethyst chime ({@link #success}) / extinguish + smoke ({@link #refuse})</li>
 * </ul>
 *
 * Vanilla meanings are not redefined: hissing still means an explosion.
 */
public final class Signals {
    public static final Color VIOLET = Color.fromRGB(0x9A5CC6);
    public static final Color PALE = Color.fromRGB(0xE8E0F0);
    public static final Color DANGER = Color.fromRGB(0xD0342C);
    public static final Color MEND = Color.fromRGB(0x5FD068);

    private Signals() {
    }

    public static void blockable(Location at, int count) {
        World w = at.getWorld();
        w.spawnParticle(Particle.DUST, at, count, 0.3, 0.3, 0.3, 0, new Particle.DustOptions(PALE, 1.1f));
        w.spawnParticle(Particle.CRIT, at, Math.max(1, count / 3), 0.3, 0.3, 0.3, 0.05);
    }

    public static void unblockable(Location at, int count) {
        World w = at.getWorld();
        w.spawnParticle(Particle.DUST, at, count, 0.3, 0.3, 0.3, 0, new Particle.DustOptions(DANGER, 1.3f));
    }

    public static void arcane(Location at, int count) {
        World w = at.getWorld();
        w.spawnParticle(Particle.DUST, at, count, 0.25, 0.25, 0.25, 0, new Particle.DustOptions(VIOLET, 1.0f));
        w.spawnParticle(Particle.REVERSE_PORTAL, at, Math.max(1, count / 2), 0.2, 0.2, 0.2, 0.02);
    }

    public static void mend(Location at, int count) {
        at.getWorld().spawnParticle(Particle.HAPPY_VILLAGER, at, count, 0.3, 0.3, 0.3, 0);
    }

    public static void groundCrack(Location at, BlockData block, int count) {
        at.getWorld().spawnParticle(Particle.BLOCK, at, count, 0.6, 0.05, 0.6, 0.1, block);
    }

    /** A dust line from a to b, e.g. an aim line for a charging shot. */
    public static void line(Location a, Location b, Color color, double step) {
        World w = a.getWorld();
        double dist = a.distance(b);
        if (dist < 1e-3) {
            return;
        }
        var dir = b.toVector().subtract(a.toVector()).multiply(1 / dist);
        Particle.DustOptions dust = new Particle.DustOptions(color, 0.7f);
        for (double d = 0; d <= dist; d += step) {
            w.spawnParticle(Particle.DUST, a.clone().add(dir.clone().multiply(d)), 1, 0, 0, 0, 0, dust);
        }
    }

    /** A flat ring of dust at y, used for expanding waves and zone edges. */
    public static void ring(Location center, double radius, Color color, int points) {
        World w = center.getWorld();
        Particle.DustOptions dust = new Particle.DustOptions(color, 1.0f);
        for (int i = 0; i < points; i++) {
            double a = Math.PI * 2 * i / points;
            w.spawnParticle(Particle.DUST, center.clone().add(Math.cos(a) * radius, 0, Math.sin(a) * radius),
                    1, 0, 0, 0, 0, dust);
        }
    }

    public static void heavyHum(Location at) {
        at.getWorld().playSound(at, Sound.BLOCK_BEACON_AMBIENT, SoundCategory.HOSTILE, 1.4f, 0.5f);
        at.getWorld().playSound(at, Sound.BLOCK_RESPAWN_ANCHOR_CHARGE, SoundCategory.HOSTILE, 0.8f, 0.6f);
    }

    public static void lightClick(Location at) {
        at.getWorld().playSound(at, Sound.BLOCK_AMETHYST_BLOCK_HIT, SoundCategory.HOSTILE, 1.0f, 1.4f);
    }

    public static void projectileRing(Location at) {
        at.getWorld().playSound(at, Sound.BLOCK_AMETHYST_BLOCK_RESONATE, SoundCategory.HOSTILE, 1.0f, 1.8f);
    }

    /** Rising tone; progress 0..1. Call every 2-4 ticks during a wind-up. */
    public static void charge(Location at, float progress) {
        float pitch = 0.6f + 1.3f * Math.max(0, Math.min(1, progress));
        at.getWorld().playSound(at, Sound.BLOCK_NOTE_BLOCK_CHIME, SoundCategory.HOSTILE, 0.8f, pitch);
    }

    /** Stagger / poise break: a crack and a burst of crits. */
    public static void stagger(Location at) {
        World w = at.getWorld();
        w.playSound(at, Sound.BLOCK_AMETHYST_CLUSTER_BREAK, SoundCategory.HOSTILE, 1.2f, 0.6f);
        w.playSound(at, Sound.ENTITY_ZOMBIE_BREAK_WOODEN_DOOR, SoundCategory.HOSTILE, 0.5f, 1.5f);
        w.spawnParticle(Particle.CRIT, at, 24, 0.4, 0.5, 0.4, 0.25);
    }

    public static void success(Location at) {
        at.getWorld().playSound(at, Sound.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.BLOCKS, 1.0f, 1.2f);
        at.getWorld().spawnParticle(Particle.END_ROD, at, 8, 0.25, 0.25, 0.25, 0.03);
    }

    public static void refuse(Location at) {
        at.getWorld().playSound(at, Sound.BLOCK_FIRE_EXTINGUISH, SoundCategory.BLOCKS, 0.5f, 1.6f);
        at.getWorld().spawnParticle(Particle.SMOKE, at, 6, 0.2, 0.1, 0.2, 0.01);
    }

    /** One short gray action-bar line, only when the reason would otherwise be unclear. */
    public static void hint(Player player, Component text) {
        player.sendActionBar(text.color(NamedTextColor.GRAY));
    }
}
