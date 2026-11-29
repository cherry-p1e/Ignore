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

        /**
         * Darkens bare ground: replaces the block at {@code (x, y, z)} with
         * {@code part} only if it is plain end stone (never a tree, a crystal
         * or ground cover). Used for the shade under crowns.
         */
        void ground(int x, int y, int z, Part part);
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
    private static final long SHADE_SALT = 0x428A2F98D728AE22L;
    private static final long DRIFT_SALT = 0x7137449123EF65CDL;

    private final Canvas canvas;
    private final Random random;
    private final long seed;
    private final List<int[]> planted = new ArrayList<>();
    private final Map<Species, Integer> grown = new HashMap<>();
    /** The tree being planted is its group's hero: tallest of its kind, and broad ones buttressed. */
    private boolean hero;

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
        group(spots);
        int[] mid = surface.get(surface.size() / 2);
        double density = GroundCover.noise(seed ^ DENSITY_SALT, mid[0] / 40.0, mid[2] / 40.0);
        int wanted = 2 + (int) Math.round(density * 3) + random.nextInt(2);
        int bigWanted = 1 + (int) Math.round(density * 2);
        int saplingsWanted = 2 + random.nextInt(3);
        int trees = 0;
        int big = 0;
        int saplings = 0;
        int tries = 0;
        boolean first = true;
        for (int[] spot : spots) {
            if ((trees >= wanted && saplings >= saplingsWanted) || tries > 80) {
                break;
            }
            Species species = first ? heroPick(spot[0], spot[2]) : pick(spot[0], spot[2]);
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
            hero = first;
            first = false;
            Species done = plant(species, spot);
            hero = false;
            if (done == Species.SAPLING) {
                saplings++;
            } else if (done != null) {
                trees++;
                big += done.big ? 1 : 0;
            }
        }
        undergrowth(surface);
    }

    /**
     * Orders the shuffled spots so that a chunk's trees stand as one group
     * instead of evenly spread: the first usable spot is the group's hero
     * tree, and the rest follow by distance from it (with jitter), so the
     * younger trees and saplings come up around their parent and the far
     * side of the chunk stays an open clearing when the stand is thin.
     */
    private void group(List<int[]> spots) {
        int[] anchor = spots.get(0);
        for (int[] spot : spots) {
            if (!voidEdge(spot[0], spot[1], spot[2])) {
                anchor = spot;
                break;
            }
        }
        Map<int[], Double> order = new HashMap<>();
        for (int[] spot : spots) {
            double dx = spot[0] - anchor[0];
            double dz = spot[2] - anchor[2];
            order.put(spot, Math.sqrt(dx * dx + dz * dz) + random.nextDouble() * 5);
        }
        order.put(anchor, -1.0);
        spots.sort((a, b) -> Double.compare(order.get(a), order.get(b)));
    }

    /** The group's hero: always a big tree, spire or broad by the grove noise. */
    Species heroPick(int x, int z) {
        double g = GroundCover.noise(seed ^ GROVE_SALT, x / 36.0, z / 36.0);
        return random.nextDouble() < 0.15 + 0.7 * g ? Species.SPIRE : Species.BROAD;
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
        double fallen = 0.1;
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
                plan.prune();
                plan.commit();
                shade(plan, spot);
                planted.add(new int[] {spot[0], spot[2], (int) Math.ceil(kind.radius * scale)});
                grown.merge(kind, 1, Integer::sum);
                return kind;
            }
        }
        return null;
    }

    /**
     * Darker ground under a committed tree's crown: tuff (smooth basalt
     * near the trunk) on bare end stone, in noisy patches that are densest
     * under the middle of each clump and fray at its rim, so the canopy
     * reads on the floor as a shadow instead of a stencil.
     */
    private void shade(Plan plan, int[] spot) {
        if (plan.canopy.isEmpty()) {
            return;
        }
        Map<Long, Double> cover = new HashMap<>();
        for (double[] c : plan.canopy) {
            int reach = (int) Math.ceil(c[2] * 1.2);
            for (int dx = -reach; dx <= reach; dx++) {
                for (int dz = -reach; dz <= reach; dz++) {
                    int x = (int) Math.floor(c[0]) + dx;
                    int z = (int) Math.floor(c[1]) + dz;
                    double d = Math.hypot(x + 0.5 - c[0], z + 0.5 - c[1]) / (c[2] * 1.2);
                    if (d < 1) {
                        cover.merge(((long) x << 32) | (z & 0xFFFFFFFFL), 1 - d * d, Math::max);
                    }
                }
            }
        }
        for (Map.Entry<Long, Double> e : cover.entrySet()) {
            int x = (int) (e.getKey() >> 32);
            int z = (int) (long) e.getKey().intValue();
            double n = GroundCover.noise(seed ^ SHADE_SALT, x / 3.0, z / 3.0);
            // Kept light: in game the shade must stay a hint under the crowns,
            // the amethyst and calcite of the floor still leading.
            if (e.getValue() < 0.35 || n > 0.5 * e.getValue() - 0.05) {
                continue;
            }
            for (int y = spot[1] + 2; y >= spot[1] - 3; y--) {
                if (!canvas.inBounds(x, y, z)) {
                    break;
                }
                if (!canvas.isAir(x, y, z)) {
                    if (canvas.inBounds(x, y + 1, z) && canvas.isAir(x, y + 1, z)) {
                        double near = Math.hypot(x - spot[0], z - spot[2]);
                        canvas.ground(x, y, z, near < 4 && hash(seed, x, y, z) < 0.3 ? Part.SMOOTH_BASALT : Part.TUFF);
                    }
                    break;
                }
            }
        }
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
        int height = Math.max(7, (int) Math.round((hero ? 21 + r.nextInt(6) : 14 + r.nextInt(11)) * scale));
        double base = 2.0 + 1.5 * Math.clamp((height - 12) / 14.0, 0.0, 1.0);
        Face lean = Face.SIDES[r.nextInt(4)];
        int leanEvery = Math.max(4, height / 4 + r.nextInt(Math.max(1, height / 4)));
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
        double turn = r.nextDouble() * Math.PI * 2;
        for (int s = 0; s < shards; s++) {
            double level = 0.3 + 0.55 * (s + r.nextDouble()) / shards;
            int[] from = core[Math.min(height - 1, (int) (height * level))];
            double angle = turn + s * GOLDEN;
            int dx = (int) Math.round(Math.cos(angle) * 1.4);
            int dz = (int) Math.round(Math.sin(angle) * 1.4);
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

    /** The golden angle: limbs this far apart around a trunk never line up. */
    private static final double GOLDEN = Math.PI * (3 - Math.sqrt(5));

    /**
     * A massive crystal tree, built against the lollipop look: a 2x2 dark
     * trunk (a third of them buttressed to about 4x4 at the foot) that leans
     * a little in one direction and ends in a thinner leader; wide roots;
     * 4-6 limbs at different heights, spaced by the golden angle, the low
     * ones long and flat, the high ones short and steep, each forking; and
     * flattened crystal clumps only at the limb tips, with sky between them,
     * darker underneath.
     */
    private void broad(Plan plan, Random r, int[] spot, double scale) {
        int x = spot[0];
        int y = spot[1];
        int z = spot[2];
        double cool = cool(x, z);
        int trunk = Math.max(8, (int) Math.round((hero ? 13 + r.nextInt(2) : 11 + r.nextInt(4)) * scale));
        boolean massive = scale >= 0.95 && (hero || r.nextInt(3) == 0);
        double leanAngle = r.nextDouble() * Math.PI * 2;
        double leanRate = 0.07 + r.nextDouble() * 0.07;
        double leanX = Math.cos(leanAngle) * leanRate;
        double leanZ = Math.sin(leanAngle) * leanRate;
        for (int i = 1; i <= trunk; i++) {
            int ox = (int) Math.round(leanX * Math.max(0, i - 3));
            int oz = (int) Math.round(leanZ * Math.max(0, i - 3));
            for (int[] c : CORE2) {
                if (!plan.core(x + c[0] + ox, y, i, z + c[1] + oz, bark(r))) {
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
        double mx = x + 1.0;
        double mz = z + 1.0;
        roots(plan, r, mx - 0.5, y, mz - 0.5, massive ? 6 + r.nextInt(3) : 4 + r.nextInt(3), massive ? 2.5 : 1.6, massive ? 5 : 4);
        long crownSeed = r.nextLong();
        int limbs = (scale >= 0.95 ? 4 + r.nextInt(2) : 4) + (massive ? 1 : 0);
        double turn = r.nextDouble() * Math.PI * 2;
        for (int k = 0; k < limbs; k++) {
            double up = k / (double) (limbs - 1);
            double at = trunk * (0.5 + 0.45 * (k + 0.2 + 0.6 * r.nextDouble()) / limbs);
            double yaw = turn + k * GOLDEN + (r.nextDouble() - 0.5) * 0.3;
            double length = (8.4 - 4.4 * up) * (0.85 + 0.3 * r.nextDouble()) * scale;
            double rise = 0.25 + 0.55 * up + 0.1 * r.nextDouble();
            double sx = mx + leanX * Math.max(0, at - 3);
            double sz = mz + leanZ * Math.max(0, at - 3);
            double clump = (2.2 + 0.9 * r.nextDouble()) * scale;
            int forks = length >= 6.5 && massive ? 2 : length >= 3 ? 1 : 0;
            plan.bough(sx, y + at, sz, yaw, rise, length, forks, k == 0 ? 0.5 : 0.3, clump, crownSeed + k, r, cool);
        }
        double topX = mx + leanX * (trunk - 3) - 0.5;
        double topZ = mz + leanZ * (trunk - 3) - 0.5;
        int leader = 2 + r.nextInt(2);
        plan.limb(topX, y + trunk, topZ, topX + leanX * 4 * leader, y + trunk + leader, topZ + leanZ * 4 * leader, 0, r);
        double top = (2.3 + r.nextDouble() * 0.8) * scale;
        plan.clump(topX + leanX * 4 * leader, y + trunk + leader + top * 0.4, topZ + leanZ * 4 * leader,
                top, top * 0.6, top * (0.85 + 0.3 * r.nextDouble()), crownSeed - 1, r, cool);
        plan.scatter(r, mx, y, mz, 2.5, 6.5, 0.32);
        plan.decorate(r, 0.04, 0.03, 0.16);
        plan.thorns(r, 0.02);
    }

    /**
     * A young crystal tree, between a sapling and a full broad tree: a one
     * block trunk with a slight lean, 2-3 limbs at different heights by the
     * golden angle and small flattened clumps at their tips and on top.
     */
    private void young(Plan plan, Random r, int[] spot, double scale) {
        int x = spot[0];
        int y = spot[1];
        int z = spot[2];
        int trunk = Math.max(4, (int) Math.round((6 + r.nextInt(4)) * scale));
        double cool = cool(x, z);
        double leanAngle = r.nextDouble() * Math.PI * 2;
        double leanX = Math.cos(leanAngle) * 0.12;
        double leanZ = Math.sin(leanAngle) * 0.12;
        for (int i = 1; i <= trunk; i++) {
            int ox = (int) Math.round(leanX * Math.max(0, i - 2));
            int oz = (int) Math.round(leanZ * Math.max(0, i - 2));
            if (i > 1 && (ox != 0 || oz != 0)) {
                plan.put(x + ox, y + i - 1, z + oz, bark(r));
            }
            if (!plan.trunk(x + ox, y + i, z + oz, bark(r))) {
                return;
            }
        }
        if (scale >= 0.8) {
            roots(plan, r, x, y, z, 3 + r.nextInt(2), 1.0, 2);
        }
        long crownSeed = r.nextLong();
        int limbs = scale >= 0.8 ? 2 + r.nextInt(2) : 2;
        double turn = r.nextDouble() * Math.PI * 2;
        for (int k = 0; k < limbs; k++) {
            double up = limbs == 1 ? 1 : k / (double) (limbs - 1);
            double at = trunk * (0.5 + 0.4 * up) + r.nextDouble();
            double yaw = turn + k * GOLDEN;
            double length = (3.8 - 1.4 * up) * (0.85 + 0.3 * r.nextDouble()) * scale;
            double sx = x + 0.5 + leanX * Math.max(0, at - 2);
            double sz = z + 0.5 + leanZ * Math.max(0, at - 2);
            double clump = (1.6 + 0.6 * r.nextDouble()) * scale;
            plan.bough(sx, y + at, sz, yaw, 0.45 + 0.4 * up, length, length >= 3 ? 1 : 0, 0, clump,
                    crownSeed + k, r, cool);
        }
        double tx = x + 0.5 + leanX * (trunk - 2);
        double tz = z + 0.5 + leanZ * (trunk - 2);
        double top = (1.8 + r.nextDouble() * 0.7) * scale;
        plan.clump(tx, y + trunk + 1 + top * 0.3, tz, top, top * 0.65, top, crownSeed - 1, r, cool);
        plan.scatter(r, x + 0.5, y, z + 0.5, 1.5, 4, 0.22);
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
        plan.clump(x + 0.5, y + stem + 1.5, z + 0.5, radius, radius * 0.7, radius, r.nextLong(), r, cool(x, z));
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
        double turn = r.nextDouble() * Math.PI * 2;
        double cx = x + (wide ? 1.0 : 0.5);
        double cz = z + (wide ? 1.0 : 0.5);
        for (int b = 0; b < branches; b++) {
            double angle = turn + b * GOLDEN;
            double from = y + 2 + (height - 3) * (b + 0.5 + 0.4 * (r.nextDouble() - 0.5)) / branches;
            double length = (wide ? 2.5 + r.nextInt(3) : 1.5 + r.nextInt(2)) + (wide ? 1 : 0.5);
            double rise = 0.5 + 0.5 * r.nextDouble();
            plan.limb(cx, from, cz, cx + Math.cos(angle) * length, from + rise * length,
                    cz + Math.sin(angle) * length, wide ? 0.4 : 0, r);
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
            double drift = GroundCover.noise(seed ^ DRIFT_SALT, x / 6.0, z / 6.0);
            double roll = random.nextDouble() / (0.25 + 1.5 * drift * drift);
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
        /** Crown clumps as {x, z, radius}: where the tree shades the ground. */
        final List<double[]> canopy = new ArrayList<>();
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
         * A limb of bark from one point to another (block coordinates,
         * fractions allowed), sampled every quarter block and kept
         * 6-connected so it never hangs on edge contacts. Along the first
         * {@code thick} share of its length a second block lies under it.
         */
        void limb(double x0, double y0, double z0, double x1, double y1, double z1, double thick, Random r) {
            double length = Math.sqrt((x1 - x0) * (x1 - x0) + (y1 - y0) * (y1 - y0) + (z1 - z0) * (z1 - z0));
            int steps = Math.max(1, (int) Math.ceil(length * 4));
            int px = (int) Math.floor(x0);
            int py = (int) Math.floor(y0);
            int pz = (int) Math.floor(z0);
            for (int i = 1; i <= steps; i++) {
                double t = i / (double) steps;
                int cx = (int) Math.floor(x0 + (x1 - x0) * t);
                int cy = (int) Math.floor(y0 + (y1 - y0) * t);
                int cz = (int) Math.floor(z0 + (z1 - z0) * t);
                while (px != cx || py != cy || pz != cz) {
                    if (px != cx) {
                        px += Integer.signum(cx - px);
                    } else if (pz != cz) {
                        pz += Integer.signum(cz - pz);
                    } else {
                        py += Integer.signum(cy - py);
                    }
                    put(px, py, pz, bark(r));
                    if (t <= thick) {
                        put(px, py - 1, pz, bark(r));
                    }
                }
            }
        }

        /**
         * A limb that leaves the trunk at {@code (x, y, z)} towards
         * {@code yaw}, climbing {@code rise} blocks per block outwards. With
         * {@code forks} left it splits about 60 % along into two shorter,
         * steeper children that spread apart; the last tips carry clumps of
         * radius about {@code clump} (varied by up to 30 %).
         */
        void bough(double x, double y, double z, double yaw, double rise, double length, int forks, double thick,
                double clump, long lumps, Random r, double cool) {
            double run = forks > 0 ? length * (0.55 + 0.1 * r.nextDouble()) : length;
            double ex = x + Math.cos(yaw) * run;
            double ey = y + rise * run;
            double ez = z + Math.sin(yaw) * run;
            limb(x, y, z, ex, ey, ez, thick, r);
            if (forks > 0) {
                double rest = length - run;
                double spread = 0.45 + 0.3 * r.nextDouble();
                for (int side = -1; side <= 1; side += 2) {
                    double childLength = rest * (1.0 + 0.35 * r.nextDouble());
                    bough(ex, ey, ez, yaw + side * spread, rise + 0.15 + 0.25 * r.nextDouble(), childLength,
                            forks - 1, 0, clump * 0.88, lumps * 31 + side, r, cool);
                }
                return;
            }
            double rx = clump * (0.7 + 0.6 * r.nextDouble());
            double rz = rx * (0.8 + 0.4 * r.nextDouble());
            double ry = rx * (0.55 + 0.1 * r.nextDouble());
            clump(ex, ey + ry * 0.45, ez, rx, ry, rz, lumps, r, cool);
        }

        /**
         * A flattened, lumpy crystal clump around {@code (cx, cy, cz)}: a
         * noise-eroded ellipsoid with a domed underside (never a flat lid),
         * hollow inside, ragged at the rim. Smooth 3D patches split it into
         * amethyst and cool crystal ({@code cool} is roughly the cyan share).
         * Value follows the light: the underside is darker (tinted glass,
         * purple glass, a little crying obsidian), the top lighter
         * (light-blue glass, budding amethyst, pearlescent froglights).
         * A rare verdant froglight glows inside cyan crystal. Its footprint
         * is remembered so the ground under it can be shaded.
         */
        void clump(double cx, double cy, double cz, double rx, double ry, double rz, long lumps, Random r, double cool) {
            canopy.add(new double[] {cx, cz, Math.max(rx, rz)});
            int x0 = (int) Math.floor(cx - rx * 1.15);
            int x1 = (int) Math.floor(cx + rx * 1.15);
            int y0 = (int) Math.floor(cy - ry * 1.15);
            int y1 = (int) Math.floor(cy + ry * 1.15);
            int z0 = (int) Math.floor(cz - rz * 1.15);
            int z1 = (int) Math.floor(cz + rz * 1.15);
            for (int y = y0; y <= y1; y++) {
                double dy = y + 0.5 - cy;
                double ny = dy / (dy < 0 ? ry * 0.8 : ry);
                for (int x = x0; x <= x1; x++) {
                    for (int z = z0; z <= z1; z++) {
                        double nx = (x + 0.5 - cx) / rx;
                        double nz = (z + 0.5 - cz) / rz;
                        double d = nx * nx + ny * ny + nz * nz;
                        double edge = 0.7 + 0.5 * noise3(lumps, x / 2.2, y / 2.2, z / 2.2);
                        if (d > edge || d < edge * 0.3) {
                            continue;
                        }
                        if (d > edge * 0.6 && hash(lumps, x, y, z) < 0.1) {
                            continue;
                        }
                        double roll = r.nextDouble();
                        boolean cyan = noise3(lumps ^ PATCH_SALT, x / 2.6, y / 2.6, z / 2.6) < cool;
                        double v = dy / ry;
                        Part part;
                        if (v > -0.1 && d > edge * 0.6 && hash(lumps ^ LIGHT_SALT, x, y, z) < 0.025) {
                            part = cyan && hash(lumps, x, z, y) < 0.3 ? Part.VERDANT_LIGHT : Part.PEARL_LIGHT;
                        } else if (v < -0.25) {
                            part = cyan
                                    ? roll < 0.55 ? Part.TINTED_GLASS : Part.CYAN_GLASS
                                    : roll < 0.35 ? Part.TINTED_GLASS
                                    : roll < 0.6 ? Part.PURPLE_GLASS
                                    : roll < 0.66 ? Part.CRYING_OBSIDIAN
                                    : Part.AMETHYST;
                        } else if (v > 0.35) {
                            part = cyan
                                    ? roll < 0.6 ? Part.LIGHT_BLUE_GLASS : Part.CYAN_GLASS
                                    : roll < 0.14 ? Part.BUDDING : Part.AMETHYST;
                        } else if (cyan) {
                            part = roll < 0.1 ? Part.TINTED_GLASS
                                    : roll < 0.35 ? Part.LIGHT_BLUE_GLASS
                                    : Part.CYAN_GLASS;
                        } else {
                            part = roll < 0.06 ? Part.PURPLE_GLASS
                                    : roll < 0.1 ? Part.BUDDING
                                    : Part.AMETHYST;
                        }
                        put(x, y, z, part);
                    }
                }
            }
        }

        /**
         * Crystals on the ground around a trunk at {@code (cx, cz)}: between
         * {@code from} and {@code to} blocks out, densest next to the trunk
         * ({@code chance}) and thinning outwards, where shards would fall
         * and seed. Each sits on solid ground within a block of {@code y}.
         */
        void scatter(Random r, double cx, int y, double cz, double from, double to, double chance) {
            int reach = (int) Math.ceil(to);
            for (int dx = -reach; dx <= reach; dx++) {
                for (int dz = -reach; dz <= reach; dz++) {
                    int x = (int) Math.floor(cx) + dx;
                    int z = (int) Math.floor(cz) + dz;
                    double d = Math.hypot(x + 0.5 - cx, z + 0.5 - cz);
                    if (d < from || d > to) {
                        continue;
                    }
                    double fall = 1 - (d - from) / (to - from);
                    if (r.nextDouble() >= chance * fall * fall) {
                        continue;
                    }
                    for (int g = y + 1; g >= y - 1; g--) {
                        if (!canvas.inBounds(x, g, z) || !canvas.inBounds(x, g + 1, z)) {
                            break;
                        }
                        if (solidAt(x, g, z) && free(x, g + 1, z)) {
                            put(x, g + 1, z, r.nextInt(5) == 0 ? Part.CLUSTER : randomBud(r), Face.UP);
                            break;
                        }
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

        /**
         * Drops solid blocks that do not connect (through edges or corners)
         * to anything already solid in the world, such as a lone crystal left
         * by a ragged clump rim, then any crystal that lost its support.
         */
        void prune() {
            Part[] parts = Part.values();
            java.util.ArrayDeque<int[]> queue = new java.util.ArrayDeque<>();
            java.util.Set<Long> reached = new java.util.HashSet<>();
            for (int[] block : blocks.values()) {
                if (!parts[block[3]].solid) {
                    continue;
                }
                search:
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dy = -1; dy <= 1; dy++) {
                        for (int dz = -1; dz <= 1; dz++) {
                            int x = block[0] + dx;
                            int y = block[1] + dy;
                            int z = block[2] + dz;
                            if (!planned(x, y, z) && canvas.inBounds(x, y, z) && canvas.isSolid(x, y, z)) {
                                reached.add(key(block[0], block[1], block[2]));
                                queue.add(block);
                                break search;
                            }
                        }
                    }
                }
            }
            while (!queue.isEmpty()) {
                int[] block = queue.poll();
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dy = -1; dy <= 1; dy++) {
                        for (int dz = -1; dz <= 1; dz++) {
                            long k = key(block[0] + dx, block[1] + dy, block[2] + dz);
                            int[] next = blocks.get(k);
                            if (next != null && parts[next[3]].solid && reached.add(k)) {
                                queue.add(next);
                            }
                        }
                    }
                }
            }
            blocks.entrySet().removeIf(e -> parts[e.getValue()[3]].solid && !reached.contains(e.getKey()));
            Face[] faces = Face.values();
            blocks.values().removeIf(b -> parts[b[3]].attached()
                    && !solidAt(b[0] - faces[b[4]].dx, b[1] - faces[b[4]].dy, b[2] - faces[b[4]].dz));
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
