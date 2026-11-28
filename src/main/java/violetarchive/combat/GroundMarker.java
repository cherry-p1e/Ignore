package violetarchive.combat;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;
import violetarchive.core.Transients;

/**
 * A flat square of stained glass that grows from nothing to the danger zone
 * over the wind-up, so the hit lands exactly when the marker is full size.
 * Red glass = unblockable zone, white = blockable, purple = arcane.
 */
public final class GroundMarker {
    private final BlockDisplay display;

    private GroundMarker(BlockDisplay display) {
        this.display = display;
    }

    public static GroundMarker grow(Plugin plugin, Location center, double radius, Material glass, int windupTicks) {
        Location at = center.clone();
        at.setYaw(0);
        at.setPitch(0);
        BlockDisplay d = at.getWorld().spawn(at, BlockDisplay.class, e -> {
            e.setBlock(glass.createBlockData());
            e.setTransformation(square(0));
            e.setBrightness(new Display.Brightness(15, 15));
            Transients.tag(e);
        });
        float size = (float) (radius * 2);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!d.isValid()) {
                return;
            }
            d.setInterpolationDelay(0);
            d.setInterpolationDuration(Math.max(1, windupTicks - 1));
            d.setTransformation(square(size));
        }, 1L);
        return new GroundMarker(d);
    }

    private static Transformation square(float size) {
        return new Transformation(new Vector3f(-size / 2, 0.02f, -size / 2), new AxisAngle4f(),
                new Vector3f(size, 0.03f, size), new AxisAngle4f());
    }

    public void remove() {
        Transients.remove(display);
    }
}
