package violetarchive.world.forest;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Pure geometry of the amethyst forest: picks tree species, shapes them and
 * scatters undergrowth. It knows nothing of Bukkit; the populator hands it a
 * {@link Canvas} over its {@code LimitedRegion}, and tests hand it an in-memory
 * one. Every tree is planned in full before anything is written: if any block
 * of the plan lies outside the canvas, the tree is planned again smaller, and
 * if even a sapling does not fit, nothing is written, so trees near the
 * region edge never look cut off. Deterministic for a given {@link Random}.
 */
public final class ForestGrower {

    /** Block faces in world axes (north is -z, east is +x). */
    public enum Face {
        UP(0, 1, 0), DOWN(0, -1, 0), NORTH(0, 0, -1), SOUTH(0, 0, 1), EAST(1, 0, 0), WEST(-1, 0, 0);

        public final int dx;
        public final int dy;
        public final int dz;

        Face(int dx, int dy, int dz) {
            this.dx = dx;
            this.dy = dy;
            this.dz = dz;
        }

        static final Face[] SIDES = {NORTH, SOUTH, EAST, WEST};

        static Face horizontal(int dx, int dz) {
            if (Math.abs(dx) >= Math.abs(dz)) {
                return dx >= 0 ? EAST : WEST;
            }
            return dz >= 0 ? SOUTH : NORTH;
        }
    }

    /**
     * What the forest is made of: crystal growth on End stone geology.
     * Pale calcite and amethyst lead; dark stone (deepslate, blackstone,
     * basalt, tuff, obsidian) gives value contrast; cyan, light-blue and
     * tinted glass are the cool second crystal hue; pearlescent froglights,
     * a very rare verdant froglight in cyan crystal and end rods are the
     * points of light. Attached parts need a solid block behind their facing.
     */
    public enum Part {
        CALCITE(true), TUFF(true), SMOOTH_BASALT(true), DEEPSLATE(true), BLACKSTONE(true),
        OBSIDIAN(true),
        AMETHYST(true), BUDDING(true), PURPLE_GLASS(true), CRYING_OBSIDIAN(true),
        CYAN_GLASS(true), LIGHT_BLUE_GLASS(true), TINTED_GLASS(true),
        PEARL_LIGHT(true), VERDANT_LIGHT(true),
        SMALL_BUD(false), MEDIUM_BUD(false), LARGE_BUD(false), CLUSTER(false), END_ROD(false);

        public final boolean solid;

        Part(boolean solid) {
            this.solid = solid;
        }

        public boolean attached() {
            return this == SMALL_BUD || this == MEDIUM_BUD || this == LARGE_BUD || this == CLUSTER
                    || this == END_ROD;
        }

        /** Dark bark that light-thorns (end rods) sprout from. */
        boolean dark() {
            return this == DEEPSLATE || this == BLACKSTONE || this == SMOOTH_BASALT || this == TUFF;
        }
    }

    /** Where the forest is drawn. Reads are only made where {@link #inBounds} is true. */
    public interface Canvas {
        boolean inBounds(int x, int y, int z);

        boolean isAir(int x, int y, int z);

        boolean isSolid(int x, int y, int z);

        void set(int x, int y, int z, Part part, Face facing);
    }

    /**
     * Tree kinds. {@link #radius} is the ground footprint used to keep trees
     * apart; {@link #reach} is how far the full-size tree (decorations
     * included) can spread from its spot, so it is only planted where all of
     * that lies inside the region; {@link #big} trees are limited per chunk.
     */
    public enum Species {
        SPIRE(4, 12, true), BROAD(7, 15, true), YOUNG(3, 9, false), SAPLING(1, 3, false),
        DEAD(3, 7, false), FALLEN(4, 15, false);

        final int radius;
        final int reach;
        final boolean big;

        Species(int radius, int reach, boolean big) {
            this.radius = radius;
            this.reach = reach;
            this.big = big;
        }
    }

    /** Scales tried for one tree, largest first. */
    private static final double[] SCALES = {1.0, 0.8, 0.62};
    /** Broad trees keep their 2x2 trunk: one smaller try, then a young tree. */
    private static final double[] BROAD_SCALES = {1.0, 0.85};
    /** How high above its spot the tallest tree reaches (spire tip, crown top, crystals). */
    private static final int TOP = 32;
    /** A 2x2 trunk: the spot is its north-west column. */
    private static final int[][] CORE2 = {{0, 0}, {1, 0}, {0, 1}, {1, 1}};
    /** The ring of columns around a 2x2 trunk, without corners. */
    private static final int[][] RING2 = {{-1, 0}, {-1, 1}, {2, 0}, {2, 1}, {0, -1}, {1, -1}, {0, 2}, {1, 2}};
    private static final long GROVE_SALT = 0x6A09E667F3BCC909L;
    private static final long DENSITY_SALT = 0x3C6EF372FE94F82BL;
    private static final long TINT_SALT = 0xA54FF53A5F1D36F1L;
    private static final long PATCH_SALT = 0x510E527FADE682D1L;
    private static final long LIGHT_SALT = 0x9B05688C2B3E6C1FL;

    private final Canvas canvas;
    private final Random random;
    private final long seed;
    private final List<int[]> planted = new ArrayList<>();
    private final Map<Species, Integer> grown = new HashMap<>();

    public ForestGrower(Canvas canvas, Random random, long seed) {
        this.canvas = canvas;
        this.random = random;
        this.seed = seed;
    }

    /** How many trees of each kind were grown so far (for tests and previews). */
    public Map<Species, Integer> grown() {
        return grown;
    }

    /**
     * Grows trees and undergrowth on {@code surface}: {x, y, z} of ground
     * blocks with air above, all inside one chunk: 2-6 trees (1-3 of them
     * big, more where the stand is dense) and 2-4 saplings. Every tree is
     * only planted where all of it fits in the region at full size, so big
     * trees are not shrunk at the region edge.
     */
    public void grow(List<int[]> surface) {
        if (surface.isEmpty()) {
            return;
        }
        List<int[]> spots = new ArrayList<>(surface);
        Collections.shuffle(spots, random);
        int[] mid = surface.get(surface.size() / 2);
        double density = GroundCover.noise(seed ^ DENSITY_SALT, mid[0] / 40.0, mid[2] / 40.0);
        int wanted = 2 + (int) Math.round(density * 3) + random.nextInt(2);
        int bigWanted = 1 + (int) Math.round(density * 2);
        int saplingsWanted = 2 + random.nextInt(3);
        int trees = 0;
        int big = 0;
        int saplings = 0;
        int tries = 0;
        for (int[] spot : spots) {
            if ((trees >= wanted && saplings >= saplingsWanted) || tries > 80) {
                break;
            }
            Species species = pick(spot[0], spot[2]);
            if (species.big && big >= bigWanted) {
                species = species == Species.BROAD ? Species.YOUNG : Species.SAPLING;
            }
            if (species == Species.SAPLING ? saplings >= saplingsWanted : trees >= wanted) {
                continue;
            }
            if (!separated(spot[0], spot[2], species.radius) || voidEdge(spot[0], spot[1], spot[2])) {
                continue;
            }
            if (species != Species.SAPLING && crowded(spot[0], spot[1], spot[2], species.big ? 3 : 2)) {
                continue;
            }
            if (!fits(spot, species.reach)) {
                continue;
            }
            tries++;
            Species done = plant(species, spot);
            if (done == Species.SAPLING) {
                saplings++;
            } else if (done != null) {
                trees++;
                big += done.big ? 1 : 0;
            }
        }
        undergrowth(surface);
    }

    /** True if everything within {@code reach} of {@code spot}, up to the tallest tree top, is inside the region. */
    private boolean fits(int[] spot, int reach) {
        return canvas.inBounds(spot[0] - reach, spot[1] - 4, spot[2] - reach)
                && canvas.inBounds(spot[0] + reach + 1, spot[1] + TOP, spot[2] + reach + 1);
    }

    /** Species by grove noise: some groves are spire fields, others broad canopies. */
    Species pick(int x, int z) {
        double g = GroundCover.noise(seed ^ GROVE_SALT, x / 36.0, z / 36.0);
        double spire = 0.08 + 0.75 * g * g;
        double broad = 0.08 + 0.75 * (1 - g) * (1 - g);
        double young = 0.10 + 0.12 * (1 - g);
        double sapling = 0.24;
        double dead = 0.07;
        double fallen = 0.07;
        double roll = random.nextDouble() * (spire + broad + young + sapling + dead + fallen);
        if ((roll -= spire) < 0) {
            return Species.SPIRE;
        }
        if ((roll -= broad) < 0) {
            return Species.BROAD;
        }
        if ((roll -= young) < 0) {
            return Species.YOUNG;
        }
        if ((roll -= sapling) < 0) {
            return Species.SAPLING;
        }
        if ((roll -= dead) < 0) {
            return Species.DEAD;
        }
        return Species.FALLEN;
    }

    /**
     * Share of cool cyan crystal in crowns around {@code x, z}, 0.12..0.8.
     * A slow 56-block noise, so neighbouring groves read as violet stands
     * with cyan flecks or cyan-glass canopies with amethyst flecks.
     */
    double cool(int x, int z) {
        double n = GroundCover.noise(seed ^ TINT_SALT, x / 56.0, z / 56.0);
        double t = Math.clamp((n - 0.3) / 0.4, 0.0, 1.0);
        t = t * t * (3 - 2 * t);
        return 0.12 + 0.68 * t;
    }

    /** Plants one tree of {@code species} at {@code spot}, ignoring spacing (previews and tests). */
    void plantOne(Species species, int[] spot) {
        plant(species, spot);
    }

    /**
     * Plans the tree in full and writes it only if every block fits; if not,
     * tries it smaller, then a smaller kind (broad to young tree), then a
     * sapling. Returns the kind that was grown, or null.
     */
    private Species plant(Species species, int[] spot) {
        long treeSeed = random.nextLong();
        List<Species> order = new ArrayList<>();
        order.add(species);
        if (species == Species.BROAD) {
            order.add(Species.YOUNG);
        }
        if (species != Species.SAPLING) {
            order.add(Species.SAPLING);
        }
        for (Species kind : order) {
            double[] scales = switch (kind) {
                case SAPLING -> new double[] {1.0};
                case BROAD -> BROAD_SCALES;
                default -> SCALES;
            };
            for (double scale : scales) {
                Plan plan = new Plan();
                Random shape = new Random(treeSeed);
                switch (kind) {
                    case SPIRE -> spire(plan, shape, spot, scale);
                    case BROAD -> broad(plan, shape, spot, scale);
                    case YOUNG -> young(plan, shape, spot, scale);
                    case SAPLING -> sapling(plan, shape, spot);
                    case DEAD -> dead(plan, shape, spot, scale);
                    case FALLEN -> fallen(plan, shape, spot, scale);
                }
                if (plan.blocked || plan.blocks.isEmpty()) {
                    return null;
                }
                if (plan.clipped) {
                    continue;
                }
                plan.commit();
                planted.add(new int[] {spot[0], spot[2], (int) Math.ceil(kind.radius * scale)});
                grown.merge(kind, 1, Integer::sum);
                return kind;
            }
        }
        return null;
    }

    // ---------------------------------------------------------------- species

    /**
     * Tall tapering crystal spire, up to 7 wide at the foot, with shards
     * jutting out and small spires around its foot.
     */
    private void spire(Plan plan, Random r, int[] spot, double scale) {
        int x = spot[0];
        int y = spot[1];
        int z = spot[2];
        int height = Math.max(7, (int) Math.round((14 + r.nextInt(13)) * scale));
        double base = 2.0 + 1.5 * Math.clamp((height - 12) / 14.0, 0.0, 1.0);
        Face lean = Face.SIDES[r.nextInt(4)];
        int leanEvery = r.nextBoolean() ? Math.max(4, height / 3 + r.nextInt(Math.max(1, height / 3))) : Integer.MAX_VALUE;
        int cx = x;
        int cz = z;
        if (!plan.trunk(x, y + 1, z, Part.CALCITE)) {
            return;
        }
        int[][] core = new int[height][];
        for (int i = 0; i < height; i++) {
            if (i > 0 && i % leanEvery == 0) {
                cx += lean.dx;
                cz += lean.dz;
            }
            double t = i / (double) (height - 1);
            double radius = base * Math.pow(1 - t, 0.9) + (t < 0.92 ? 0.3 : 0);
            int at = y + 1 + i;
            core[i] = new int[] {cx, at, cz};
            int reach = (int) Math.floor(radius);
            for (int dx = -reach; dx <= reach; dx++) {
                for (int dz = -reach; dz <= reach; dz++) {
                    if (dx * dx + dz * dz > radius * radius + 0.3) {
                        continue;
                    }
                    Part part = spireMaterial(r, t, dx == 0 && dz == 0);
                    if (i == 0 && !plan.footing(cx + dx, y, cz + dz, part)) {
                        continue;
                    }
                    plan.put(cx + dx, at, cz + dz, part);
                }
            }
        }
        int[] tip = core[height - 1];
        plan.put(tip[0], tip[1] + 1, tip[2], Part.CLUSTER, Face.UP);
        int shards = height / 4 + r.nextInt(2);
        for (int s = 0; s < shards; s++) {
            int[] from = core[(int) (height * (0.3 + 0.55 * r.nextDouble()))];
            int dx = r.nextInt(3) - 1;
            int dz = r.nextInt(3) - 1;
            if (dx == 0 && dz == 0) {
                dx = 1;
            }
            int length = 2 + r.nextInt(height >= 18 ? 3 : 2);
            int px = from[0];
            int py = from[1];
            int pz = from[2];
            for (int k = 1; k <= length; k++) {
                px += dx;
                pz += dz;
                if (k > 1 || r.nextBoolean()) {
                    py++;
                }
                plan.put(px, py, pz, r.nextInt(4) == 0 ? Part.BUDDING : Part.AMETHYST);
            }
            plan.put(px + dx, py, pz + dz, Part.CLUSTER, Face.horizontal(dx, dz));
            plan.put(px, py + 1, pz, Part.LARGE_BUD, Face.UP);
        }
        if (scale >= 0.8) {
            int satellites = 1 + r.nextInt(3);
            int ring = (int) Math.ceil(base) + 1;
            for (int s = 0; s < satellites; s++) {
                double angle = r.nextDouble() * Math.PI * 2;
                int dist = ring + r.nextInt(2);
                int sx = x + (int) Math.round(Math.cos(angle) * dist);
                int sz = z + (int) Math.round(Math.sin(angle) * dist);
                if (!plan.solidAt(sx, y, sz)) {
                    continue;
                }
                int small = 3 + r.nextInt(height >= 18 ? 4 : 3);
                int ox = Integer.signum(sx - x);
                int oz = Integer.signum(sz - z);
                int px = sx;
                int pz = sz;
                for (int k = 0; k < small; k++) {
                    if (k == small / 2 + 1) {
                        px += ox;
                        pz += oz;
                    }
                    plan.put(px, y + 1 + k, pz, k == small - 1 && r.nextBoolean() ? Part.BUDDING : Part.AMETHYST);
                    if (k < small / 2 && small >= 6) {
                        plan.put(px - ox, y + 1 + k, pz, Part.CALCITE);
                    }
                }
                plan.put(px, y + 1 + small, pz, Part.CLUSTER, Face.UP);
            }
        }
        plan.decorate(r, 0.06, 0.05, 0.08);
    }

    private static Part spireMaterial(Random r, double t, boolean center) {
        double roll = r.nextDouble();
        if (t < 0.3) {
            return roll < (t < 0.08 ? 0.3 : 0.15) ? Part.TUFF : Part.CALCITE;
        }
        if (t < 0.65) {
            if (!center && roll > 0.975) {
                return Part.PEARL_LIGHT;
            }
            return roll < (center ? 0.35 : 0.2) ? Part.CALCITE : Part.AMETHYST;
        }
        return roll < 0.2 ? Part.BUDDING : roll < 0.27 ? Part.PURPLE_GLASS : Part.AMETHYST;
    }

    /**
     * A massive crystal tree: a 2x2 dark trunk (a third of them buttressed
     * to about 4x4 at the foot) with wide roots, two tiers of thick
     * diagonal branches and a big lumpy, half-hollow crown on each branch
     * end and on top.
     */
    private void broad(Plan plan, Random r, int[] spot, double scale) {
        int x = spot[0];
        int y = spot[1];
        int z = spot[2];
        double cool = cool(x, z);
        int trunk = Math.max(7, (int) Math.round((9 + r.nextInt(6)) * scale));
        boolean massive = scale >= 0.95 && r.nextInt(3) == 0;
        for (int i = 1; i <= trunk + 1; i++) {
            for (int[] c : CORE2) {
                if (!plan.core(x + c[0], y, i, z + c[1], bark(r))) {
                    return;
                }
            }
        }
        int flare = massive ? 3 + r.nextInt(2) : 1 + r.nextInt(2);
        for (int[] c : RING2) {
            int high = massive ? flare - r.nextInt(2) : r.nextInt(3) == 0 ? 0 : flare - r.nextInt(2);
            for (int i = 1; i <= high; i++) {
                Part part = i == 1 && r.nextInt(3) == 0 ? Part.BLACKSTONE : bark(r);
                if (i == 1 && !plan.footing(x + c[0], y, z + c[1], part)) {
                    break;
                }
                plan.put(x + c[0], y + i, z + c[1], part);
            }
        }
        double mx = x + 0.5;
        double mz = z + 0.5;
        roots(plan, r, mx, y, mz, massive ? 6 + r.nextInt(3) : 4 + r.nextInt(3), massive ? 2.5 : 1.6, massive ? 5 : 4);
        long crownSeed = r.nextLong();
        int branches = scale >= 0.95 ? 3 + r.nextInt(3) : 3;
        double turn = r.nextDouble() * Math.PI * 2;
        for (int b = 0; b < branches; b++) {
            double angle = turn + b * Math.PI * 2 / branches + (r.nextDouble() - 0.5) * 0.8;
            double cos = Math.cos(angle);
            double sin = Math.sin(angle);
            boolean low = b % 2 == 1;
            int from = low ? (int) (trunk * 0.55) + r.nextInt(2) : trunk - 2 - r.nextInt(2);
            int length = (int) Math.round((low ? 4 + r.nextInt(4) : 3 + r.nextInt(4)) * scale);
            int sx = cos >= 0 ? x + 1 : x;
            int sz = sin >= 0 ? z + 1 : z;
            int ex = (int) Math.round(mx + cos * (length + 1));
            int ez = (int) Math.round(mz + sin * (length + 1));
            int ey = y + from + Math.max(2, (int) Math.round(length * (0.55 + r.nextDouble() * 0.45)));
            plan.branch(sx, y + from, sz, ex, ey, ez, r, 0.5);
            double rx = (2.8 + r.nextDouble() * 1.4) * scale;
            double ry = rx * (0.7 + r.nextDouble() * 0.25);
            double rz = (2.8 + r.nextDouble() * 1.4) * scale;
            plan.crown(ex, ey + 1, ez, rx, ry, rz, crownSeed + b, r, cool);
        }
        double top = (4.2 + r.nextDouble() * 1.3) * scale;
        plan.crown(x + r.nextInt(2), y + trunk + 2, z + r.nextInt(2), top, top * 0.85, top, crownSeed - 1, r, cool);
        plan.decorate(r, 0.04, 0.03, 0.16);
        plan.thorns(r, 0.02);
    }

    /** A young crystal tree: the size between a sapling and a full broad tree, one block thick. */
    private void young(Plan plan, Random r, int[] spot, double scale) {
        int x = spot[0];
        int y = spot[1];
        int z = spot[2];
        int trunk = Math.max(3, (int) Math.round((5 + r.nextInt(4)) * scale));
        double cool = cool(x, z);
        for (int i = 1; i <= trunk + 1; i++) {
            if (!plan.trunk(x, y + i, z, bark(r))) {
                return;
            }
        }
        if (scale >= 0.8) {
            roots(plan, r, x, y, z, 3 + r.nextInt(2), 1.0, 2);
        }
        long crownSeed = r.nextLong();
        int branches = scale >= 0.8 ? 2 + r.nextInt(2) : 2;
        double turn = r.nextDouble() * Math.PI * 2;
        for (int b = 0; b < branches; b++) {
            double angle = turn + b * Math.PI * 2 / branches + (r.nextDouble() - 0.5) * 0.9;
            int from = Math.max(2, trunk - 1 - r.nextInt(2) - (b % 2));
            int length = Math.max(1, (int) Math.round((2 + r.nextInt(3)) * scale));
            int ex = x + (int) Math.round(Math.cos(angle) * length);
            int ez = z + (int) Math.round(Math.sin(angle) * length);
            int ey = y + from + Math.max(1, (int) Math.round(length * (0.6 + r.nextDouble() * 0.5)));
            plan.branch(x, y + from, z, ex, ey, ez, r, 0);
            double rx = (1.8 + r.nextDouble() * 1.0) * scale;
            double ry = rx * (0.8 + r.nextDouble() * 0.25);
            double rz = (1.8 + r.nextDouble() * 1.0) * scale;
            plan.crown(ex, ey + 1, ez, rx, ry, rz, crownSeed + b, r, cool);
        }
        double top = (2.4 + r.nextDouble() * 1.0) * scale;
        plan.crown(x, y + trunk + 2, z, top, top * 0.9, top, crownSeed - 1, r, cool);
        plan.decorate(r, 0.04, 0.03, 0.16);
        plan.thorns(r, 0.03);
    }

    /**
     * Roots on the ground around a trunk centred at {@code cx, cz}:
     * {@code count} dark ridges starting {@code from} out, up to
     * {@code longest} blocks long, following the ground a block up or down.
     */
    private static void roots(Plan plan, Random r, double cx, int y, double cz, int count, double from, int longest) {
        double turn = r.nextDouble() * Math.PI * 2;
        for (int k = 0; k < count; k++) {
            double angle = turn + k * Math.PI * 2 / count + (r.nextDouble() - 0.5) * 0.6;
            int length = 1 + r.nextInt(longest);
            int ground = y;
            for (int step = 0; step < length; step++) {
                int px = (int) Math.floor(cx + Math.cos(angle) * (from + step));
                int pz = (int) Math.floor(cz + Math.sin(angle) * (from + step));
                if (plan.solidAt(px, ground + 1, pz) && !plan.planned(px, ground + 1, pz)) {
                    ground++;
                } else if (!plan.solidAt(px, ground, pz)) {
                    ground--;
                }
                if (!plan.solidAt(px, ground, pz)) {
                    break;
                }
                plan.put(px, ground + 1, pz, r.nextInt(3) == 0 ? Part.SMOOTH_BASALT : Part.BLACKSTONE);
            }
        }
    }

    /** Short stem with a tiny crown, or a crystal tuft on the ground. */
    private void sapling(Plan plan, Random r, int[] spot) {
        int x = spot[0];
        int y = spot[1];
        int z = spot[2];
        if (r.nextInt(3) == 0) {
            int high = 1 + r.nextInt(2);
            for (int i = 1; i <= high; i++) {
                if (!plan.trunk(x, y + i, z, i == high && r.nextBoolean() ? Part.BUDDING : Part.AMETHYST)) {
                    return;
                }
            }
            plan.put(x, y + high + 1, z, Part.CLUSTER, Face.UP);
            plan.decorate(r, 0.45, 0, 0);
            return;
        }
        int stem = 1 + r.nextInt(3);
        for (int i = 1; i <= stem; i++) {
            if (!plan.trunk(x, y + i, z, r.nextInt(3) == 0 ? Part.TUFF : Part.DEEPSLATE)) {
                return;
            }
        }
        double radius = 1.0 + r.nextDouble() * 0.7;
        plan.crown(x, y + stem + 1, z, radius, radius * 0.8, radius, r.nextLong(), r, cool(x, z));
        plan.put(x, y + stem + 1, z, Part.BUDDING);
        plan.decorate(r, 0.12, 0.1, 0.2);
    }

    /**
     * A bare, weathered trunk with stubby branches; the taller ones are 2x2
     * with a broken, jagged top and a few buttresses.
     */
    private void dead(Plan plan, Random r, int[] spot, double scale) {
        int x = spot[0];
        int y = spot[1];
        int z = spot[2];
        int height = Math.max(4, (int) Math.round((7 + r.nextInt(7)) * scale));
        boolean wide = height >= 10;
        int[][] cells = wide ? CORE2 : new int[][] {{0, 0}};
        for (int i = 1; i <= height; i++) {
            for (int c = 0; c < cells.length; c++) {
                if (c > 0 && i > height - 3 && r.nextInt(5) < 2 + (i - (height - 3))) {
                    continue;
                }
                Part part = i > height - 2 ? Part.SMOOTH_BASALT : r.nextInt(3) == 0 ? Part.TUFF : Part.BLACKSTONE;
                if (!plan.core(x + cells[c][0], y, i, z + cells[c][1], part)) {
                    return;
                }
            }
        }
        if (wide) {
            for (int[] c : RING2) {
                if (r.nextInt(3) == 0) {
                    Part part = r.nextBoolean() ? Part.BLACKSTONE : Part.SMOOTH_BASALT;
                    if (plan.footing(x + c[0], y, z + c[1], part)) {
                        plan.put(x + c[0], y + 1, z + c[1], part);
                    }
                }
            }
        }
        int branches = wide ? 2 + r.nextInt(3) : 1 + r.nextInt(2);
        for (int b = 0; b < branches; b++) {
            Face side = Face.SIDES[r.nextInt(4)];
            int sx = wide && side.dx > 0 ? x + 1 : x;
            int sz = wide && side.dz > 0 ? z + 1 : z;
            int from = y + 2 + r.nextInt(Math.max(1, height - 3));
            int length = wide ? 2 + r.nextInt(3) : 1 + r.nextInt(2);
            for (int k = 1; k <= length; k++) {
                Part part = r.nextBoolean() ? Part.BLACKSTONE : Part.SMOOTH_BASALT;
                plan.put(sx + side.dx * k, from + k, sz + side.dz * k, part);
                if (wide && k == 1) {
                    plan.put(sx + side.dx * k, from, sz + side.dz * k, part);
                }
            }
        }
        plan.decorate(r, 0.05, 0.08, 0);
        plan.thorns(r, 0.05);
    }

    /**
     * A toppled log lying on the ground next to its broken stump, crystals
     * sprouting from its top; long logs are 2x2 thick.
     */
    private void fallen(Plan plan, Random r, int[] spot, double scale) {
        int x = spot[0];
        int y = spot[1];
        int z = spot[2];
        Face dir = Face.SIDES[r.nextInt(4)];
        Face side = dir.dx != 0 ? Face.SOUTH : Face.EAST;
        int length = Math.max(3, (int) Math.round((6 + r.nextInt(6)) * scale));
        boolean thick = length >= 8;
        int width = thick ? 2 : 1;
        int stump = thick ? 2 + r.nextInt(2) : 2;
        for (int w = 0; w < width; w++) {
            int sx = x + side.dx * w;
            int sz = z + side.dz * w;
            int high = w == 0 ? stump : stump - 1;
            for (int i = 1; i <= high; i++) {
                Part part = i == 1 ? Part.DEEPSLATE : r.nextBoolean() ? Part.TUFF : Part.SMOOTH_BASALT;
                if (!plan.core(sx, y, i, sz, part)) {
                    return;
                }
            }
        }
        int start = thick ? 3 : 2;
        int gaps = 0;
        for (int k = start; k < length + start; k++) {
            int layers = thick && k < length + start - 1 ? 2 : 1;
            int lx = x + dir.dx * k;
            int lz = z + dir.dz * k;
            if (!plan.solidAt(lx, y, lz) && ++gaps > 1) {
                break;
            }
            if (!plan.free(lx, y + 1, lz)) {
                break;
            }
            for (int w = 0; w < width; w++) {
                int wx = lx + side.dx * w;
                int wz = lz + side.dz * w;
                for (int l = 1; l <= layers; l++) {
                    double roll = r.nextDouble();
                    Part part = roll < 0.25 ? Part.TUFF : roll < 0.4 ? Part.SMOOTH_BASALT : Part.DEEPSLATE;
                    if (l == 1 && !plan.solidAt(wx, y, wz) && !plan.free(wx, y, wz)) {
                        break;
                    }
                    plan.put(wx, y + l, wz, part);
                }
                int top = r.nextInt(6);
                if (top < 2) {
                    plan.put(wx, y + layers + 1, wz, top == 0 ? Part.CLUSTER : Part.MEDIUM_BUD, Face.UP);
                } else if (top == 2 && r.nextBoolean()) {
                    plan.put(wx, y + layers + 1, wz, Part.END_ROD, Face.UP);
                }
            }
        }
        plan.decorate(r, 0.08, 0, 0);
        plan.thorns(r, 0.02);
    }

    /** Dark bark of broad trees: mostly deepslate, some tuff and blackstone. */
    private static Part bark(Random r) {
        int roll = r.nextInt(10);
        return roll < 2 ? Part.TUFF : roll < 3 ? Part.BLACKSTONE : Part.DEEPSLATE;
    }

    // ------------------------------------------------------------- undergrowth

    private void undergrowth(List<int[]> surface) {
        for (int[] spot : surface) {
            int x = spot[0];
            int y = spot[1] + 1;
            int z = spot[2];
            double roll = random.nextDouble();
            if (roll >= 0.055) {
                continue;
            }
            if (!canvas.inBounds(x, y, z) || !canvas.isAir(x, y, z) || !canvas.isSolid(x, spot[1], z)) {
                continue;
            }
            if (roll < 0.006) {
                canvas.set(x, y, z, Part.END_ROD, Face.UP);
            } else if (roll < 0.018) {
                tuft(x, y, z);
            } else {
                canvas.set(x, y, z, randomBud(random), Face.UP);
            }
        }
    }

    /** A knee-high crystal shrub: one block with crystals on top and sides. */
    private void tuft(int x, int y, int z) {
        if (!canvas.inBounds(x, y + 1, z) || !canvas.isAir(x, y + 1, z)) {
            return;
        }
        canvas.set(x, y, z, random.nextInt(3) == 0 ? Part.CALCITE : Part.AMETHYST, Face.UP);
        canvas.set(x, y + 1, z, Part.CLUSTER, Face.UP);
        for (Face side : Face.SIDES) {
            int sx = x + side.dx;
            int sz = z + side.dz;
            if (random.nextInt(3) == 0 && canvas.inBounds(sx, y, sz) && canvas.isAir(sx, y, sz)) {
                canvas.set(sx, y, sz, randomBud(random), side);
            }
        }
    }

    static Part randomBud(Random r) {
        int roll = r.nextInt(10);
        if (roll < 3) {
            return Part.SMALL_BUD;
        }
        if (roll < 6) {
            return Part.MEDIUM_BUD;
        }
        if (roll < 8) {
            return Part.LARGE_BUD;
        }
        return Part.CLUSTER;
    }

    // ------------------------------------------------------------------ rules

    private boolean separated(int x, int z, int radius) {
        for (int[] tree : planted) {
            int dx = tree[0] - x;
            int dz = tree[1] - z;
            int gap = Math.max(3, tree[2] + radius);
            if (dx * dx + dz * dz < gap * gap) {
                return false;
            }
        }
        return true;
    }

    /**
     * True if a neighbouring chunk's tree already stands close by: anything
     * at head height within {@code near} blocks. Keeps walkable gaps across
     * chunk borders, where {@link #separated} cannot see.
     */
    private boolean crowded(int x, int y, int z, int near) {
        int found = 0;
        for (int dx = -near; dx <= near + 1; dx++) {
            for (int dz = -near; dz <= near + 1; dz++) {
                for (int dy = 2; dy <= 3; dy++) {
                    if (canvas.inBounds(x + dx, y + dy, z + dz) && !canvas.isAir(x + dx, y + dy, z + dz)
                            && ++found > 1) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private boolean voidEdge(int x, int y, int z) {
        for (Face face : Face.SIDES) {
            int nx = x + face.dx;
            int nz = z + face.dz;
            if (!canvas.inBounds(nx, y, nz) || !canvas.inBounds(nx, y - 1, nz)) {
                return true;
            }
            if (!canvas.isSolid(nx, y, nz) && !canvas.isSolid(nx, y - 1, nz)) {
                return true;
            }
        }
        return !canvas.inBounds(x, y - 1, z) || !canvas.isSolid(x, y - 1, z);
    }

    /** Smooth 3D value noise in 0..1, used to erode crowns into lumps. */
    static double noise3(long seed, double x, double y, double z) {
        int x0 = (int) Math.floor(x);
        int y0 = (int) Math.floor(y);
        int z0 = (int) Math.floor(z);
        double fx = smooth(x - x0);
        double fy = smooth(y - y0);
        double fz = smooth(z - z0);
        double c00 = lerp(hash(seed, x0, y0, z0), hash(seed, x0 + 1, y0, z0), fx);
        double c10 = lerp(hash(seed, x0, y0 + 1, z0), hash(seed, x0 + 1, y0 + 1, z0), fx);
        double c01 = lerp(hash(seed, x0, y0, z0 + 1), hash(seed, x0 + 1, y0, z0 + 1), fx);
        double c11 = lerp(hash(seed, x0, y0 + 1, z0 + 1), hash(seed, x0 + 1, y0 + 1, z0 + 1), fx);
        return lerp(lerp(c00, c10, fy), lerp(c01, c11, fy), fz);
    }

    private static double smooth(double t) {
        return t * t * (3 - 2 * t);
    }

    private static double lerp(double a, double b, double t) {
        return a + (b - a) * t;
    }

    static double hash(long seed, int x, int y, int z) {
        long h = seed ^ (x * 0x9E3779B97F4A7C15L) ^ (y * 0xD6E8FEB86659FD93L) ^ (z * 0xC2B2AE3D27D4EB4FL);
        h = (h ^ (h >>> 31)) * 0xBF58476D1CE4E5B9L;
        h = (h ^ (h >>> 29)) * 0x94D049BB133111EBL;
        h ^= h >>> 32;
        return (h >>> 11) * 0x1.0p-53;
    }

    // ------------------------------------------------------------------- plan

    /** One tree's blocks, written only if the whole tree fits. */
    private final class Plan {
        final Map<Long, int[]> blocks = new java.util.LinkedHashMap<>();
        /** A block of the tree would fall outside the canvas. */
        boolean clipped;
        /** The trunk's own column is taken. */
        boolean blocked;

        private static long key(int x, int y, int z) {
            return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | (y & 0xFFF);
        }

        boolean planned(int x, int y, int z) {
            return blocks.containsKey(key(x, y, z));
        }

        boolean free(int x, int y, int z) {
            return canvas.inBounds(x, y, z) && canvas.isAir(x, y, z) && !planned(x, y, z);
        }

        boolean solidAt(int x, int y, int z) {
            int[] block = blocks.get(key(x, y, z));
            if (block != null) {
                return Part.values()[block[3]].solid;
            }
            return canvas.inBounds(x, y, z) && canvas.isSolid(x, y, z);
        }

        /** A trunk block: the tree is abandoned if its spot is taken. */
        boolean trunk(int x, int y, int z, Part part) {
            if (!canvas.inBounds(x, y, z)) {
                clipped = true;
                return false;
            }
            if (!free(x, y, z)) {
                blocked = true;
                return false;
            }
            put(x, y, z, part);
            return true;
        }

        void put(int x, int y, int z, Part part) {
            put(x, y, z, part, Face.UP);
        }

        /** Plans a block if its spot is air; marks the plan clipped if it is outside. */
        void put(int x, int y, int z, Part part, Face facing) {
            if (!canvas.inBounds(x, y, z)) {
                clipped = true;
                return;
            }
            if (!canvas.isAir(x, y, z) || planned(x, y, z)) {
                return;
            }
            if (part.attached() && !solidAt(x - facing.dx, y - facing.dy, z - facing.dz)) {
                return;
            }
            blocks.put(key(x, y, z), new int[] {x, y, z, part.ordinal(), facing.ordinal()});
        }

        /**
         * A block of a wide trunk, {@code i} above the ground level {@code y}.
         * The lowest layer may grow out of a terrain bump (the block is
         * skipped) or stand over a small dip (filled down to the ground); a
         * column over the void does not fit. Any other taken block abandons
         * the tree.
         */
        boolean core(int x, int y, int i, int z, Part part) {
            int at = y + i;
            if (!canvas.inBounds(x, at, z)) {
                clipped = true;
                return false;
            }
            if (free(x, at, z)) {
                if (i == 1 && !footing(x, y, z, part)) {
                    clipped = true;
                    return false;
                }
                put(x, at, z, part);
                return true;
            }
            if (!planned(x, at, z) && canvas.isSolid(x, at, z) && (i == 1 || (i == 2 && !planned(x, y + 1, z)))) {
                return true;
            }
            blocked = true;
            return false;
        }

        /**
         * Makes sure a block at {@code y + 1} stands on something: true if
         * {@code (x, y, z)} is solid, or once the air under it is filled with
         * {@code fill} down to solid ground at most three blocks lower.
         */
        boolean footing(int x, int y, int z, Part fill) {
            if (solidAt(x, y, z)) {
                return true;
            }
            for (int d = y - 1; d >= y - 3; d--) {
                if (solidAt(x, d, z)) {
                    for (int f = d + 1; f <= y; f++) {
                        if (!free(x, f, z)) {
                            return false;
                        }
                        put(x, f, z, fill);
                    }
                    return true;
                }
            }
            return false;
        }

        /**
         * A branch: a 3D line of bark, diagonal where it climbs. Along the
         * first {@code thick} share of its length it is two blocks thick
         * (a block under it and one beside it).
         */
        void branch(int x0, int y0, int z0, int x1, int y1, int z1, Random r, double thick) {
            int steps = Math.max(Math.abs(x1 - x0), Math.max(Math.abs(y1 - y0), Math.abs(z1 - z0)));
            boolean alongX = Math.abs(x1 - x0) >= Math.abs(z1 - z0);
            for (int i = 1; i <= steps; i++) {
                double t = i / (double) steps;
                int x = (int) Math.round(x0 + (x1 - x0) * t);
                int y = (int) Math.round(y0 + (y1 - y0) * t);
                int z = (int) Math.round(z0 + (z1 - z0) * t);
                put(x, y, z, bark(r));
                if (t <= thick) {
                    put(x, y - 1, z, bark(r));
                    put(alongX ? x : x + 1, y, alongX ? z + 1 : z, bark(r));
                }
            }
        }

        /**
         * A lumpy ellipsoid crown, flatter underneath, eroded by smooth noise
         * and hollow inside. Smooth 3D patches split it into amethyst (with
         * sparse purple glass, budding amethyst and crying obsidian) and cool
         * crystal (cyan, light-blue and tinted glass); {@code cool} is roughly
         * the cyan share. A few shell blocks are pearlescent froglights, very
         * rarely a verdant one glowing inside cyan crystal.
         */
        void crown(int cx, int cy, int cz, double rx, double ry, double rz, long lumps, Random r, double cool) {
            int reachX = (int) Math.ceil(rx * 1.1);
            int reachY = (int) Math.ceil(ry * 1.1);
            int reachZ = (int) Math.ceil(rz * 1.1);
            for (int dy = -reachY; dy <= reachY; dy++) {
                double ny = dy / (dy < 0 ? ry * 0.75 : ry);
                for (int dx = -reachX; dx <= reachX; dx++) {
                    for (int dz = -reachZ; dz <= reachZ; dz++) {
                        double nx = dx / rx;
                        double nz = dz / rz;
                        double d = nx * nx + ny * ny + nz * nz;
                        int x = cx + dx;
                        int y = cy + dy;
                        int z = cz + dz;
                        double edge = 0.62 + 0.55 * noise3(lumps, x / 2.2, y / 2.2, z / 2.2);
                        if (d > edge) {
                            continue;
                        }
                        if (d < edge * 0.35 && !(dx == 0 && dz == 0 && dy <= 0)) {
                            continue;
                        }
                        if (d > edge * 0.6 && hash(lumps, x, y, z) < 0.07) {
                            continue;
                        }
                        double roll = r.nextDouble();
                        boolean cyan = noise3(lumps ^ PATCH_SALT, x / 2.6, y / 2.6, z / 2.6) < cool;
                        Part part;
                        if (d > edge * 0.6 && hash(lumps ^ LIGHT_SALT, x, y, z) < 0.02) {
                            part = cyan && hash(lumps, x, z, y) < 0.3 ? Part.VERDANT_LIGHT : Part.PEARL_LIGHT;
                        } else if (cyan) {
                            part = roll < 0.18 ? Part.TINTED_GLASS
                                    : roll < 0.45 ? Part.LIGHT_BLUE_GLASS
                                    : Part.CYAN_GLASS;
                        } else {
                            part = roll < 0.05 ? Part.PURPLE_GLASS
                                    : roll < 0.08 ? Part.BUDDING
                                    : roll < 0.09 ? Part.CRYING_OBSIDIAN
                                    : Part.AMETHYST;
                        }
                        put(x, y, z, part);
                    }
                }
            }
        }

        /**
         * Crystals on the planned solid blocks: {@code side} chance per open
         * side, {@code up} on top, {@code down} hanging underneath.
         */
        void decorate(Random r, double side, double up, double down) {
            List<int[]> solids = new ArrayList<>();
            for (int[] block : blocks.values()) {
                if (Part.values()[block[3]].solid) {
                    solids.add(block);
                }
            }
            for (int[] block : solids) {
                for (Face face : Face.values()) {
                    double chance = face == Face.UP ? up : face == Face.DOWN ? down : side;
                    if (chance <= 0 || r.nextDouble() >= chance) {
                        continue;
                    }
                    int x = block[0] + face.dx;
                    int y = block[1] + face.dy;
                    int z = block[2] + face.dz;
                    if (face == Face.DOWN && !(canvas.inBounds(x, y - 1, z) && canvas.isAir(x, y - 1, z))) {
                        continue;
                    }
                    put(x, y, z, randomBud(r), face);
                }
            }
        }

        /** End rods jutting like thorns of light from the open sides of planned dark bark. */
        void thorns(Random r, double chance) {
            List<int[]> bark = new ArrayList<>();
            for (int[] block : blocks.values()) {
                if (Part.values()[block[3]].dark()) {
                    bark.add(block);
                }
            }
            for (int[] block : bark) {
                for (Face face : Face.SIDES) {
                    if (r.nextDouble() < chance) {
                        put(block[0] + face.dx, block[1], block[2] + face.dz, Part.END_ROD, face);
                    }
                }
            }
        }

        void commit() {
            Part[] parts = Part.values();
            Face[] faces = Face.values();
            for (int[] block : blocks.values()) {
                canvas.set(block[0], block[1], block[2], parts[block[3]], faces[block[4]]);
            }
        }
    }
}
