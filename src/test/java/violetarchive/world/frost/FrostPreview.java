package violetarchive.world.frost;

import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Polygon;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.Random;
import javax.imageio.ImageIO;
import violetarchive.world.forest.GroundCover;

/**
 * Offline look at the frozen underside without a server: an island of
 * {@code chunks x chunks} chunks in a fully frozen spot, populated chunk by
 * chunk, rendered isometrically from below (the world flipped upside down)
 * and from the side. Not a test; run it by hand:
 * <pre>
 * mvn -q test-compile
 * java -cp target/classes:target/test-classes:$(cat cp.txt) violetarchive.world.frost.FrostPreview OUT_DIR [seed]
 * </pre>
 * Writes {@code frost_below_a.png}, {@code _b} (two corners, from below),
 * {@code frost_side.png} (from the side, at belly height) and
 * {@code frost_close.png} (the middle, larger).
 */
public final class FrostPreview {
    private static final Color BACKGROUND = new Color(10, 12, 20);

    private FrostPreview() {
    }

    public static void main(String[] args) throws IOException {
        File out = new File(args.length > 0 ? args[0] : ".");
        long seed = args.length > 1 ? Long.parseLong(args[1]) : -6959138535732708688L;
        int chunks = args.length > 2 ? Integer.parseInt(args[2]) : 6;
        FrostNoise noise = new FrostNoise(seed, FrostTuning.DEFAULT.coverage());
        int[] at = FrostWorld.frozenArea(noise, chunks, 3000, 0);
        FrostWorld world = new FrostWorld(chunks, 16, at[0], at[1]);
        world.island(seed, 0.9);
        world.populate(noise, FrostTuning.DEFAULT, 16, new Random(seed));
        out.mkdirs();
        int all = chunks * 16;
        ImageIO.write(render(world, 0, 0, 0, all, all, 8, true), "png", new File(out, "frost_below_a.png"));
        ImageIO.write(render(world, 2, 0, 0, all, all, 8, true), "png", new File(out, "frost_below_b.png"));
        ImageIO.write(render(world, 1, 0, 0, all, all, 8, false), "png", new File(out, "frost_side.png"));
        int q = all / 4;
        ImageIO.write(render(world, 0, q, q, all - q, all - q, 16, true), "png", new File(out, "frost_close.png"));
        System.out.println("area chunk " + at[0] + " " + at[1] + " grown=" + world.grown
                + " outOfRegionWrite=" + world.outOfRegionWrite + " overwrote=" + world.overwrote
                + " wroteTop=" + world.wroteTop);
    }

    /**
     * Renders local x in [x0, x1), z in [z0, z1) seen from one of four corners;
     * {@code below} flips the world so the underside faces the camera.
     */
    static BufferedImage render(FrostWorld world, int turn, int x0, int z0, int x1, int z1, int tile, boolean below) {
        int w = x1 - x0;
        int d = z1 - z0;
        int span = Math.max(w, d);
        int minY = 0;
        int maxY = FrostWorld.HEIGHT;
        int width = (w + d) * tile + tile * 4;
        int height = (w + d) * tile / 2 + (maxY - minY) * tile + tile * 4;
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
        g.setColor(BACKGROUND);
        g.fillRect(0, 0, width, height);
        int originX = d * tile + tile * 2;
        int originY = (maxY - minY) * tile + tile * 2;
        int[] na = turnStep(turn, 1, 0);
        int[] nb = turnStep(turn, 0, 1);
        for (int sum = 0; sum <= 2 * (span - 1); sum++) {
            for (int a = 0; a < span; a++) {
                int b = sum - a;
                if (b < 0 || b >= span) {
                    continue;
                }
                int[] xz = unturn(turn, a, b, span);
                if (xz[0] >= w || xz[1] >= d) {
                    continue;
                }
                int x = world.ox + x0 + xz[0];
                int z = world.oz + z0 + xz[1];
                for (int sy = minY; sy < maxY; sy++) {
                    int y = below ? maxY - 1 - sy : sy;
                    int up = below ? -1 : 1;
                    int code = world.get(x, y, z);
                    if (code == FrostWorld.AIR) {
                        continue;
                    }
                    boolean top = !solid(world.get(x, y + up, z));
                    boolean right = !solid(world.get(x + na[0], y, z + na[1]));
                    boolean left = !solid(world.get(x + nb[0], y, z + nb[1]));
                    if (!top && !right && !left) {
                        continue;
                    }
                    int px = originX + (a - b) * tile;
                    int py = originY + (a + b) * tile / 2 - (sy - minY) * tile;
                    drawBlock(g, code, px, py, tile, x, y, z);
                }
            }
        }
        g.dispose();
        return image;
    }

    static boolean solid(int code) {
        if (code == FrostWorld.AIR) {
            return false;
        }
        FrostGrower.Part part = FrostWorld.part(code);
        return part != FrostGrower.Part.END_ROD;
    }

    private static int[] unturn(int turn, int a, int b, int span) {
        return switch (turn & 3) {
            case 0 -> new int[] {a, b};
            case 1 -> new int[] {span - 1 - b, a};
            case 2 -> new int[] {span - 1 - a, span - 1 - b};
            default -> new int[] {b, span - 1 - a};
        };
    }

    private static int[] turnStep(int turn, int da, int db) {
        return switch (turn & 3) {
            case 0 -> new int[] {da, db};
            case 1 -> new int[] {-db, da};
            case 2 -> new int[] {-da, -db};
            default -> new int[] {db, -da};
        };
    }

    private static void drawBlock(Graphics2D g, int code, int sx, int sy, int tile, int x, int y, int z) {
        Color base = color(code, x, y, z);
        FrostGrower.Part part = FrostWorld.part(code);
        float alpha = part == FrostGrower.Part.LIGHT_BLUE_GLASS || part == FrostGrower.Part.WHITE_GLASS ? 0.65f : 1f;
        int t = part == FrostGrower.Part.END_ROD ? Math.max(1, tile / 4) : tile;
        int h = tile;
        int cx = sx;
        int cy = sy + tile / 2;
        int half = Math.max(1, t / 2);
        Polygon top = new Polygon(new int[] {cx, cx + t, cx, cx - t},
                new int[] {cy - h - half, cy - h, cy - h + half, cy - h}, 4);
        Polygon left = new Polygon(new int[] {cx - t, cx, cx, cx - t},
                new int[] {cy - h, cy - h + half, cy + half, cy}, 4);
        Polygon right = new Polygon(new int[] {cx, cx + t, cx + t, cx},
                new int[] {cy - h + half, cy - h, cy, cy + half}, 4);
        g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, alpha));
        g.setColor(shade(base, 1.0));
        g.fillPolygon(top);
        g.setColor(shade(base, 0.78));
        g.fillPolygon(left);
        g.setColor(shade(base, 0.6));
        g.fillPolygon(right);
        g.setComposite(AlphaComposite.SrcOver);
    }

    private static Color color(int code, int x, int y, int z) {
        double grain = 0.94 + 0.08 * GroundCover.hash(7, x * 31 + y, z);
        Color c;
        if (code == FrostWorld.END_STONE) {
            c = new Color(219, 222, 158);
        } else {
            c = switch (FrostWorld.part(code)) {
                case SNOW -> new Color(249, 254, 254);
                case PACKED_ICE -> new Color(141, 180, 250);
                case BLUE_ICE -> new Color(100, 150, 245);
                case CALCITE -> new Color(223, 224, 220);
                case WHITE_GLASS -> new Color(235, 240, 245);
                case LIGHT_BLUE_GLASS -> new Color(102, 153, 216);
                case END_ROD -> new Color(255, 250, 235);
                case STEM, PALE_CAP -> new Color(203, 196, 185);
                case PALE_GILLS, BROWN_GILLS -> new Color(215, 190, 150);
                case BROWN_CAP -> new Color(149, 111, 81);
                case PEARL_LIGHT -> new Color(255, 245, 230);
            };
        }
        return shade(c, grain);
    }

    private static Color shade(Color c, double f) {
        return new Color(clamp(c.getRed() * f), clamp(c.getGreen() * f), clamp(c.getBlue() * f));
    }

    private static int clamp(double v) {
        return (int) Math.max(0, Math.min(255, Math.round(v)));
    }
}
