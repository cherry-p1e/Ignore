package violetarchive.world.forest;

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

/**
 * Offline look at the forest without a server: grows a 5x5-chunk island in a
 * {@link PreviewWorld} and renders isometric PNGs with rough block colours.
 * Not a test; run it by hand:
 * <pre>
 * mvn -q test-compile
 * java -cp target/classes:target/test-classes violetarchive.world.forest.ForestPreview OUT_DIR [seed]
 * </pre>
 * Writes {@code forest_preview_a.png}, {@code _b} (two opposite corners) and
 * {@code _close} (the middle 2x2 chunks, larger), {@code _species} (four trees
 * of each species on flat ground) and {@code _big} (the spire and broad rows,
 * larger) into OUT_DIR.
 */
public final class ForestPreview {
    private static final Color BACKGROUND = new Color(18, 12, 28);

    private ForestPreview() {
    }

    public static void main(String[] args) throws IOException {
        File out = new File(args.length > 0 ? args[0] : ".");
        long seed = args.length > 1 ? Long.parseLong(args[1]) : 20261128L;
        PreviewWorld world = new PreviewWorld(5, 16);
        world.island(seed);
        world.populate(seed, 16, new Random(seed));
        out.mkdirs();
        int all = world.chunks * 16;
        ImageIO.write(render(world, 0, 0, 0, all, all, 9, 40), "png", new File(out, "forest_preview_a.png"));
        ImageIO.write(render(world, 2, 0, 0, all, all, 9, 40), "png", new File(out, "forest_preview_b.png"));
        ImageIO.write(render(world, 1, 24, 24, 56, 56, 16, 54), "png", new File(out, "forest_preview_close.png"));
        ImageIO.write(specimens(seed, 0), "png", new File(out, "forest_preview_species.png"));
        ImageIO.write(specimens(seed, 2), "png", new File(out, "forest_preview_big.png"));
        System.out.println("grown=" + world.grown + " outOfRegionWrite=" + world.outOfRegionWrite
                + " looseCrystal=" + world.looseCrystal);
    }

    /** One row per species (spire, broad, young, sapling, dead, fallen), four trees each, on flat ground. */
    static BufferedImage specimens(long seed, int rows) {
        ForestGrower.Species[] kinds = ForestGrower.Species.values();
        int cols = 4;
        int cell = 32;
        PreviewWorld world = new PreviewWorld(Math.max(kinds.length, cols) * 2, 0);
        int extent = world.chunks * 16;
        for (int x = 0; x < extent; x++) {
            for (int z = 0; z < extent; z++) {
                for (int y = 56; y <= 60; y++) {
                    world.put(x, y, z, PreviewWorld.END_STONE, 0);
                }
            }
        }
        ForestGrower grower = new ForestGrower(world.canvas(0, 0, extent, extent), new Random(seed), seed);
        for (int row = 0; row < kinds.length; row++) {
            for (int col = 0; col < cols; col++) {
                grower.plantOne(kinds[row], new int[] {col * cell + 16, 60, row * cell + 16});
            }
        }
        if (rows > 0) {
            return render(world, 0, 0, 0, cols * cell, rows * cell, 14, 56);
        }
        return render(world, 0, 0, 0, cols * cell, kinds.length * cell, 8, 56);
    }

    /**
     * Renders x in [x0, x1), z in [z0, z1), seen from one of four corners
     * ({@code turn} quarter turns), {@code tile} pixels per block edge.
     */
    static BufferedImage render(PreviewWorld world, int turn, int x0, int z0, int x1, int z1, int tile, int minY) {
        int w = x1 - x0;
        int d = z1 - z0;
        int span = Math.max(w, d);
        int maxY = 100;
        int width = (w + d) * tile + tile * 4;
        int height = (w + d) * tile / 2 + (maxY - minY) * tile + tile * 4;
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
        g.setColor(BACKGROUND);
        g.fillRect(0, 0, width, height);
        int originX = d * tile + tile * 2;
        int originY = (maxY - minY) * tile + tile * 2;
        // a and b are screen axes after the turn; draw back to front.
        for (int sum = 0; sum <= 2 * (span - 1); sum++) {
            for (int a = 0; a < span; a++) {
                int b = sum - a;
                if (b < 0 || b >= span) {
                    continue;
                }
                int[] xz = unturn(turn, a, b, span);
                int x = x0 + xz[0];
                int z = z0 + xz[1];
                if (xz[0] >= w || xz[1] >= d) {
                    continue;
                }
                for (int y = minY; y < maxY; y++) {
                    int code = world.get(x, y, z);
                    if (code == PreviewWorld.AIR) {
                        continue;
                    }
                    int[] na = turnStep(turn, 1, 0);
                    int[] nb = turnStep(turn, 0, 1);
                    boolean top = !PreviewWorld.solid(world.get(x, y + 1, z));
                    boolean right = !PreviewWorld.solid(world.get(x + na[0], y, z + na[1]));
                    boolean left = !PreviewWorld.solid(world.get(x + nb[0], y, z + nb[1]));
                    if (!top && !right && !left) {
                        continue;
                    }
                    int sx = originX + (a - b) * tile;
                    int sy = originY + (a + b) * tile / 2 - (y - minY) * tile;
                    drawBlock(g, code, sx, sy, tile, x, y, z);
                }
            }
        }
        g.dispose();
        return image;
    }

    /** Grid position (a, b) on screen back to (dx, dz) in the area. */
    private static int[] unturn(int turn, int a, int b, int span) {
        return switch (turn & 3) {
            case 0 -> new int[] {a, b};
            case 1 -> new int[] {span - 1 - b, a};
            case 2 -> new int[] {span - 1 - a, span - 1 - b};
            default -> new int[] {b, span - 1 - a};
        };
    }

    /** World step for one screen step along a and b. */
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
        double scale = 1.0;
        float alpha = 1f;
        if (code >= PreviewWorld.PART) {
            ForestGrower.Part part = ForestGrower.Part.values()[code - PreviewWorld.PART];
            scale = switch (part) {
                case SMALL_BUD -> 0.35;
                case MEDIUM_BUD -> 0.5;
                case LARGE_BUD -> 0.65;
                case CLUSTER -> 0.8;
                case END_ROD -> 0.25;
                default -> 1.0;
            };
            if (part == ForestGrower.Part.PURPLE_GLASS || part == ForestGrower.Part.CYAN_GLASS
                    || part == ForestGrower.Part.LIGHT_BLUE_GLASS || part == ForestGrower.Part.TINTED_GLASS) {
                alpha = 0.6f;
            }
        }
        int t = (int) Math.max(1, Math.round(tile * scale));
        int h = part(code) == ForestGrower.Part.END_ROD ? tile : t;
        int cx = sx;
        int cy = sy + tile / 2 + (tile - t) / 2;
        int half = t / 2 == 0 ? 1 : t / 2;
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
        if (tile >= 10) {
            g.setColor(shade(base, 0.5));
            g.drawPolygon(top);
        }
        g.setComposite(AlphaComposite.SrcOver);
    }

    private static ForestGrower.Part part(int code) {
        return code >= PreviewWorld.PART ? ForestGrower.Part.values()[code - PreviewWorld.PART] : null;
    }

    private static Color color(int code, int x, int y, int z) {
        double grain = 0.94 + 0.08 * ForestGrower.hash(7, x, y, z);
        Color c;
        if (code == PreviewWorld.END_STONE) {
            c = new Color(221, 223, 163);
        } else {
            c = switch (part(code)) {
                case CALCITE -> new Color(224, 225, 221);
                case TUFF -> new Color(108, 110, 103);
                case SMOOTH_BASALT -> new Color(74, 73, 80);
                case AMETHYST -> new Color(134, 98, 191);
                case BUDDING -> new Color(150, 105, 205);
                case PURPLE_GLASS -> new Color(127, 63, 178);
                case CRYING_OBSIDIAN -> new Color(40, 12, 70);
                case SMALL_BUD, MEDIUM_BUD -> new Color(190, 150, 235);
                case LARGE_BUD, CLUSTER -> new Color(215, 175, 250);
                case END_ROD -> new Color(245, 240, 230);
                case DEEPSLATE -> new Color(80, 80, 84);
                case BLACKSTONE -> new Color(42, 36, 41);
                case OBSIDIAN -> new Color(20, 18, 30);
                case CYAN_GLASS -> new Color(76, 127, 153);
                case LIGHT_BLUE_GLASS -> new Color(102, 153, 216);
                case TINTED_GLASS -> new Color(44, 38, 52);
                case VERDANT_LIGHT -> new Color(229, 244, 228);
                case PEARL_LIGHT -> new Color(245, 240, 239);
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
