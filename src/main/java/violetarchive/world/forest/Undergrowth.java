package violetarchive.world.forest;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Crystal undergrowth: low amethyst shrubs and bud tufts in drifts at tree
 * feet, never spread over open ground. A drift belongs to one standing tree
 * (broad, spire or young) and is laid by the chunk that grows the tree,
 * once all of that chunk's trees stand, so every position comes from the
 * tree and {@code hash(seed, x, z)} and chunks agree. It is densest at the
 * root flare and thins outward; a tree at the rim of a clearing
 * ({@link ForestLayout#presence} low) pushes a longer tongue of growth out
 * toward the light, a tree deep in a stand keeps a short, lopsided collar.
 * Bigger pieces grow near the trunk, lone buds at the drift's edge:
 * <ul>
 * <li>shrub: one block 1-2 high with a bud on top, a bud on its outer face
 * and a low block beside it along the trunk's curve;</li>
 * <li>bush: one block with a bud on it (sometimes one on its outer face);</li>
 * <li>tuft: a lone bud on the ground.</li>
 * </ul>
 * The block is amethyst; a spire's bushes and shrub side blocks are calcite
 * like its base ring; at most three blocks per piece. Only small and medium
 * buds are used: they drop nothing and never wake Shardlings, so the
 * undergrowth adds no reward and no ambush trigger (the few clusters at tree
 * feet stay the forest's harvest). Shrubs and bushes keep a free column
 * around them, tufts may gather. Pieces stand only on ground blocks (end
 * stone, the amethyst shed, calcite) with three blocks of air above, never
 * at a void edge, never near another tree's trunk, roots or log, and only
 * fill air.
 */
final class Undergrowth {
    enum Size { SHRUB, BUSH, TUFT }

    /** One block of a piece; a crystal grows out of the block behind its facing. */
    record Block(int x, int y, int z, ForestGrower.Part part, ForestGrower.Face facing) {
    }

    /** One placed piece. */
    record Piece(Size size, List<Block> blocks) {
    }

    /** Pieces per column where a drift is densest (before the density knob). */
    static final double PEAK = 0.85;
    /** How far the drift reaches on the trunk's shaded side, as a share of its reach toward the light. */
    static final double BACK = 0.2;
    private static final long PICK_SALT = 0x3243F6A8885A308DL;
    private static final long SIZE_SALT = 0x13198A2E03707344L;
    private static final long RAG_SALT = 0xA4093822299F31D0L;
    private static final long LOBE_SALT = 0x082EFA98EC4E6C89L;
    private static final long TOP_SALT = 0x452821E638D01377L;
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    private final ForestGrower.Canvas canvas;
    private final long seed;
    private final double density;
    private final List<Piece> pieces = new ArrayList<>();

    Undergrowth(ForestGrower.Canvas canvas, long seed, double density) {
        this.canvas = canvas;
        this.seed = seed;
        this.density = density;
    }

    /** Every piece placed so far (for tests and previews). */
    List<Piece> pieces() {
        return pieces;
    }

    /** Drift size per kind: reach from the trunk foot deep in a stand, and the extra at a clearing's rim. */
    private static double[] reach(ForestGrower.Species species, boolean hero) {
        return switch (species) {
            case BROAD -> new double[] {hero ? 7.0 : 6.0, 3.0};
            case SPIRE -> new double[] {hero ? 6.5 : 5.5, 3.0};
            case YOUNG -> new double[] {3.5, 2.0};
            default -> null;
        };
    }

    /**
     * Grows the drift of one committed tree standing on {@code spot}.
     * {@code foot} lists the tree's solid blocks at y = 1 (spot-relative):
     * distances are taken from that footprint, roots included.
     */
    void drift(ForestGrower.Species species, boolean hero, int[] spot, List<int[]> foot) {
        double[] reach = reach(species, hero);
        if (reach == null || density <= 0 || foot.isEmpty()) {
            return;
        }
        double cx = 0;
        double cz = 0;
        for (int[] f : foot) {
            cx += spot[0] + f[0] + 0.5;
            cz += spot[2] + f[1] + 0.5;
        }
        cx /= foot.size();
        cz /= foot.size();
        double presence = ForestLayout.presence(seed, spot[0], spot[2]);
        double edge = 1 - presence;
        double gx = ForestLayout.presence(seed, spot[0] + 8, spot[2]) - ForestLayout.presence(seed, spot[0] - 8, spot[2]);
        double gz = ForestLayout.presence(seed, spot[0], spot[2] + 8) - ForestLayout.presence(seed, spot[0], spot[2] - 8);
        // Toward the light: down the presence slope at a clearing's rim, else a direction of the tree's own.
        double light = Math.hypot(gx, gz) > 0.03 ? Math.atan2(-gz, -gx)
                : GroundCover.hash(seed ^ LOBE_SALT, spot[0], spot[2]) * Math.PI * 2;
        // A second, shorter tongue off to one side on about half the trees.
        double side = GroundCover.hash(seed ^ LOBE_SALT, spot[2], spot[0]);
        double second = side < 0.5 ? light + (side < 0.25 ? 1 : -1) * (1.7 + side * 2) : Double.NaN;
        double far = reach[0] + reach[1] * edge;
        int r = (int) Math.ceil(far) + 1;
        List<ProtectedTree> others = others(spot);
        record Candidate(int x, int z, double d, double t, double order) {
        }
        List<Candidate> candidates = new ArrayList<>();
        for (int x = (int) Math.floor(cx) - r - 2; x <= (int) Math.floor(cx) + r + 2; x++) {
            for (int z = (int) Math.floor(cz) - r - 2; z <= (int) Math.floor(cz) + r + 2; z++) {
                double d = Double.MAX_VALUE;
                for (int[] f : foot) {
                    d = Math.min(d, Math.hypot(x - spot[0] - f[0], z - spot[2] - f[1]));
                }
                if (d < 1) {
                    continue;
                }
                double angle = Math.atan2(z + 0.5 - cz, x + 0.5 - cx);
                double lobe = lobe(angle - light);
                if (!Double.isNaN(second)) {
                    lobe = Math.max(lobe, 0.6 * lobe(angle - second));
                }
                double length = 1 + (far - 1) * Math.max(BACK, lobe);
                double t = (d - 1) / Math.max(0.5, length - 1);
                if (t >= 1) {
                    continue;
                }
                double rag = 0.55 + 0.9 * GroundCover.noise(seed ^ RAG_SALT, x / 4.0, z / 4.0);
                double w = Math.pow(1 - t, 0.9) * rag * PEAK * density * (0.3 + 0.7 * lobe);
                if (GroundCover.hash(seed ^ PICK_SALT, x, z) >= w) {
                    continue;
                }
                candidates.add(new Candidate(x, z, d, t, d + GroundCover.hash(seed ^ SIZE_SALT, z, x) * 0.01));
            }
        }
        candidates.sort((a, b) -> Double.compare(a.order(), b.order()));
        Set<Long> taken = new HashSet<>();
        Set<Long> used = new HashSet<>();
        for (Candidate c : candidates) {
            double s = c.t() + (GroundCover.hash(seed ^ SIZE_SALT, c.x(), c.z()) - 0.5) * 0.24;
            Size size = s < 0.16 ? Size.SHRUB : s < 0.42 ? Size.BUSH : Size.TUFT;
            place(c.x(), c.z(), size, species, spot, cx, cz, others, taken, used);
        }
    }

    /** A tongue's strength at {@code off} radians from its axis: 1 on the axis, half at about 45 degrees, none behind. */
    private static double lobe(double off) {
        double c = Math.max(0, Math.cos(off));
        return c * c * c;
    }

    /** A neighbouring layout tree: its spot and how far from it the floor stays bare. */
    private record ProtectedTree(int x, int z, int minX, int maxX, int minZ, int maxZ, double radius) {
        boolean covers(int px, int pz) {
            if (px >= minX && px <= maxX && pz >= minZ && pz <= maxZ) {
                return true;
            }
            return Math.hypot(px - x - 0.5, pz - z - 0.5) < radius;
        }
    }

    /**
     * Every other tree the layout puts near {@code spot}, whether or not it
     * has grown yet: its trunk, roots, foot crystals or log may still come.
     */
    private List<ProtectedTree> others(int[] spot) {
        List<ProtectedTree> list = new ArrayList<>();
        int cellX = Math.floorDiv(spot[0], ForestLayout.CELL);
        int cellZ = Math.floorDiv(spot[2], ForestLayout.CELL);
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                ForestLayout.Tree tree = ForestLayout.tree(seed, cellX + dx, cellZ + dz);
                if (tree == null || (tree.x() == spot[0] && tree.z() == spot[2])) {
                    continue;
                }
                double radius = switch (tree.species()) {
                    case BROAD, SPIRE -> 6.5;
                    case YOUNG -> 3.5;
                    case DEAD -> 4.0;
                    case FALLEN -> 3.5;
                };
                if (tree.species() == ForestGrower.Species.FALLEN) {
                    // A log lies east of its spot: stub plus up to 12 blocks, two wide.
                    list.add(new ProtectedTree(tree.x(), tree.z(), tree.x() - 1, tree.x() + 17,
                            tree.z() - 2, tree.z() + 3, radius));
                } else {
                    list.add(new ProtectedTree(tree.x(), tree.z(), 1, 0, 1, 0, radius));
                }
            }
        }
        return list;
    }

    private void place(int x, int z, Size size, ForestGrower.Species species, int[] spot, double cx, double cz,
            List<ProtectedTree> others, Set<Long> taken, Set<Long> used) {
        int g = ground(x, z, spot[1]);
        if (g == Integer.MIN_VALUE || used.contains(column(x, z)) || !free(x, z, others, taken)) {
            return;
        }
        double top = GroundCover.hash(seed ^ TOP_SALT, x, z);
        List<Block> blocks = new ArrayList<>();
        List<int[]> columns = new ArrayList<>();
        columns.add(new int[] {x, z});
        // The way out from the trunk, on the grid: side buds face it.
        double rx = x + 0.5 - cx;
        double rz = z + 0.5 - cz;
        ForestGrower.Face out = Math.abs(rx) > Math.abs(rz) ? (rx > 0 ? ForestGrower.Face.EAST : ForestGrower.Face.WEST)
                : (rz > 0 ? ForestGrower.Face.SOUTH : ForestGrower.Face.NORTH);
        if (size == Size.TUFT) {
            blocks.add(new Block(x, g + 1, z, top < 0.45 ? ForestGrower.Part.MEDIUM_BUD : ForestGrower.Part.SMALL_BUD,
                    ForestGrower.Face.UP));
        } else {
            // One block per kind of tree: a spire's shrubs stand on calcite like its base ring.
            boolean spire = species == ForestGrower.Species.SPIRE;
            ForestGrower.Part body = spire && size == Size.BUSH ? ForestGrower.Part.CALCITE : ForestGrower.Part.AMETHYST;
            ForestGrower.Part side = spire ? ForestGrower.Part.CALCITE : ForestGrower.Part.AMETHYST;
            boolean tall = size == Size.SHRUB && top < 0.5;
            ForestGrower.Part bud = size == Size.SHRUB || spire ? ForestGrower.Part.MEDIUM_BUD
                    : top < 0.6 ? ForestGrower.Part.MEDIUM_BUD : ForestGrower.Part.SMALL_BUD;
            blocks.add(new Block(x, g + 1, z, body, ForestGrower.Face.UP));
            if (tall) {
                blocks.add(new Block(x, g + 2, z, ForestGrower.Part.AMETHYST, ForestGrower.Face.UP));
            }
            int crown = g + (tall ? 2 : 1);
            blocks.add(new Block(x, crown + 1, z, bud, ForestGrower.Face.UP));
            // A bud on the outer face of the top block.
            int ox = x + out.dx;
            int oz = z + out.dz;
            if (size == Size.SHRUB || top > 0.5) {
                int og = ground(ox, oz, spot[1]);
                if (og != Integer.MIN_VALUE && og < crown && !used.contains(column(ox, oz)) && free(ox, oz, others, taken)) {
                    blocks.add(new Block(ox, crown, oz, bud, out));
                    columns.add(new int[] {ox, oz});
                }
            }
            if (size == Size.SHRUB) {
                // A low block beside it, along the trunk's curve.
                ForestGrower.Face[] along = out.dx != 0
                        ? new ForestGrower.Face[] {ForestGrower.Face.NORTH, ForestGrower.Face.SOUTH}
                        : new ForestGrower.Face[] {ForestGrower.Face.EAST, ForestGrower.Face.WEST};
                ForestGrower.Face a = along[GroundCover.hash(seed ^ TOP_SALT, z, x) < 0.5 ? 0 : 1];
                int sx = x + a.dx;
                int sz = z + a.dz;
                if (ground(sx, sz, spot[1]) == g && !used.contains(column(sx, sz)) && free(sx, sz, others, taken)) {
                    blocks.add(new Block(sx, g + 1, sz, side, ForestGrower.Face.UP));
                    if (tall) {
                        blocks.add(new Block(sx, g + 2, sz, bud, ForestGrower.Face.UP));
                    }
                    columns.add(new int[] {sx, sz});
                }
            }
        }
        for (Block b : blocks) {
            if (!canvas.inBounds(b.x(), b.y(), b.z()) || !canvas.isAir(b.x(), b.y(), b.z())) {
                return;
            }
        }
        for (Block b : blocks) {
            canvas.set(b.x(), b.y(), b.z(), b.part(), b.facing());
        }
        for (int[] c : columns) {
            used.add(column(c[0], c[1]));
            if (size == Size.TUFT) {
                continue;
            }
            // Shrubs and bushes keep a free column around them; tufts may gather.
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    taken.add(column(c[0] + dx, c[1] + dz));
                }
            }
        }
        pieces.add(new Piece(size, blocks));
    }

    private boolean free(int x, int z, List<ProtectedTree> others, Set<Long> taken) {
        if (taken.contains(column(x, z))) {
            return false;
        }
        for (ProtectedTree o : others) {
            if (o.covers(x, z)) {
                return false;
            }
        }
        return true;
    }

    /**
     * The ground block of a column near the tree's level: the first block
     * under air going down from three above the spot, if it is ground (not a
     * root, crystal or log), has three blocks of air above it and solid
     * neighbours (no void edge). {@link Integer#MIN_VALUE} if not.
     */
    private int ground(int x, int z, int level) {
        for (int y = level + 3; y >= level - 4; y--) {
            if (!canvas.inBounds(x, y, z)) {
                return Integer.MIN_VALUE;
            }
            if (canvas.isAir(x, y, z)) {
                continue;
            }
            if (y > level + 2 || !canvas.isGround(x, y, z)) {
                return Integer.MIN_VALUE;
            }
            for (int up = 1; up <= 3; up++) {
                if (!canvas.inBounds(x, y + up, z) || !canvas.isAir(x, y + up, z)) {
                    return Integer.MIN_VALUE;
                }
            }
            for (int[] s : SIDES) {
                int nx = x + s[0];
                int nz = z + s[1];
                if (!canvas.inBounds(nx, y, nz) || !canvas.inBounds(nx, y - 1, nz)
                        || !canvas.isSolid(nx, y, nz) && !canvas.isSolid(nx, y - 1, nz)) {
                    return Integer.MIN_VALUE;
                }
            }
            return canvas.inBounds(x, y - 1, z) && canvas.isSolid(x, y - 1, z) ? y : Integer.MIN_VALUE;
        }
        return Integer.MIN_VALUE;
    }

    private static long column(int x, int z) {
        return ((long) x << 32) | (z & 0xFFFFFFFFL);
    }
}
