package violetarchive.world.forest;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Places the amethyst forest into one chunk. It knows nothing of Bukkit; the
 * populator hands it a {@link Canvas} over its {@code LimitedRegion}, and
 * tests hand it an in-memory one. Where trees stand comes from
 * {@link ForestLayout} (per world position, so chunks agree); what they look
 * like from {@link TreeShape}; this class turns a shape into blocks by rule
 * (one structure block, one mass block and a sparse accent per tree), fits
 * it to the ground and the region, and writes it only if all of it fits:
 * if any block would fall outside the canvas, the tree is planned again
 * smaller, otherwise skipped, so trees never look cut off. It also clears
 * vanilla chorus plants rooted in forest chunks, lays the amethyst shed
 * under crowns, the few crystals at tree feet and, after all of a chunk's trees
 * stand, their crystal {@link Undergrowth}. Deterministic for a seed.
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
    }

    /**
     * What the forest is made of. Per tree at most three: a dark structure
     * block (deepslate for living trees and logs, blackstone for dead ones,
     * calcite at a spire's foot), one crystal mass (amethyst; budding
     * amethyst looks the same) and a sparse accent (clusters, a pearlescent
     * froglight under a lobe, an end rod on a dead limb). Deepslate keeps
     * its grain along the limb ({@link Face} UP, EAST or SOUTH is the axis).
     * Attached parts need a solid block behind their facing.
     */
    public enum Part {
        CALCITE(true), DEEPSLATE(true), BLACKSTONE(true), AMETHYST(true), BUDDING(true), PEARL_LIGHT(true),
        SMALL_BUD(false), MEDIUM_BUD(false), LARGE_BUD(false), CLUSTER(false), END_ROD(false);

        public final boolean solid;

        Part(boolean solid) {
            this.solid = solid;
        }

        public boolean attached() {
            return !solid;
        }
    }

    /** Where the forest is drawn. Reads are only made where {@link #inBounds} is true. */
    public interface Canvas {
        boolean inBounds(int x, int y, int z);

        boolean isAir(int x, int y, int z);

        boolean isSolid(int x, int y, int z);

        /** True for a vanilla chorus plant or flower. */
        boolean isChorus(int x, int y, int z);

        void set(int x, int y, int z, Part part, Face facing);

        /** Turns a chorus block into air (only ever called on chorus). */
        void clear(int x, int y, int z);

        /**
         * Replaces the block at {@code (x, y, z)} with {@code part} only if
         * it is plain end stone (never a tree, a crystal or other ground).
         * Used for the amethyst shed under crowns.
         */
        void ground(int x, int y, int z, Part part);

        /**
         * True for floor the undergrowth may stand on: end stone, the
         * amethyst shed or calcite (never a root, log, crystal or chorus).
         */
        boolean isGround(int x, int y, int z);

        /** True if the chunk is amethyst forest (chorus rooted there is cleared). */
        default boolean isForestChunk(long seed, int chunkX, int chunkZ) {
            return ForestNoise.isForestChunk(seed, chunkX, chunkZ);
        }
    }

    /**
     * Tree kinds, told apart by silhouette. {@link #radius} is the crown
     * radius {@link ForestLayout} keeps trees apart by (heroes larger);
     * {@link #big} kinds win spacing contests against small ones.
     */
    public enum Species {
        BROAD(8, 10, true), SPIRE(6, 7, true), YOUNG(5, 5, false), DEAD(3, 3, false), FALLEN(5, 5, false);

        private final int radius;
        private final int heroRadius;
        final boolean big;

        Species(int radius, int heroRadius, boolean big) {
            this.radius = radius;
            this.heroRadius = heroRadius;
            this.big = big;
        }

        public int radius(boolean hero) {
            return hero ? heroRadius : radius;
        }
    }

    /** Scales tried for one tree, largest first, when it does not fit the region. */
    private static final double[] SCALES = {1.0, 0.85, 0.7};
    /** Columns around the chunk searched for chorus plants rooted in the forest. */
    static final int CHORUS_MARGIN = 12;
    /** Column scan step for chorus: End island tops are much thicker. */
    private static final int SCAN_STRIDE = 4;
    private static final long SHADE_SALT = 0x428A2F98D728AE22L;
    private static final long FOOT_SALT = 0x7137449123EF65CDL;

    private final Canvas canvas;
    private final long seed;
    private final Map<Species, Integer> grown = new EnumMap<>(Species.class);
    private final Undergrowth undergrowth;
    /** Trees committed by the last {@link #grow} call or {@link #plantOne}, waiting for their drift. */
    private final List<Committed> committed = new ArrayList<>();
    private int chorusCleared;

    /** A tree written to the canvas: its kind, spot and solid footprint at y = 1 (spot-relative x, z). */
    private record Committed(Species species, boolean hero, int[] spot, List<int[]> foot) {
    }

    public ForestGrower(Canvas canvas, long seed) {
        this(canvas, seed, 1.0);
    }

    /** @param undergrowth density of the crystal undergrowth at tree feet (1 = default, 0 = none) */
    public ForestGrower(Canvas canvas, long seed, double undergrowth) {
        this.canvas = canvas;
        this.seed = seed;
        this.undergrowth = new Undergrowth(canvas, seed, undergrowth);
    }

    /** The undergrowth pieces placed so far (for tests and previews). */
    List<Undergrowth.Piece> undergrowth() {
        return undergrowth.pieces();
    }

    /** How many trees of each kind were grown so far (for tests and previews). */
    public Map<Species, Integer> grown() {
        return grown;
    }

    /** Chorus blocks removed so far (for tests). */
    int chorusCleared() {
        return chorusCleared;
    }

    // ---------------------------------------------------------------- forest

    /**
     * Grows the trees whose spot ({@link ForestLayout}) lies in the chunk.
     * {@code surface} holds {x, y, z} of the chunk's ground blocks with air
     * above; a spot without such ground, or at a void edge, stays empty.
     */
    public void grow(int chunkX, int chunkZ, List<int[]> surface) {
        Map<Long, int[]> ground = new HashMap<>();
        for (int[] s : surface) {
            ground.put(column(s[0], s[2]), s);
        }
        int baseX = chunkX << 4;
        int baseZ = chunkZ << 4;
        for (int cx = Math.floorDiv(baseX, ForestLayout.CELL); cx <= Math.floorDiv(baseX + 15, ForestLayout.CELL); cx++) {
            for (int cz = Math.floorDiv(baseZ, ForestLayout.CELL); cz <= Math.floorDiv(baseZ + 15, ForestLayout.CELL); cz++) {
                ForestLayout.Tree tree = ForestLayout.tree(seed, cx, cz);
                if (tree == null || tree.x() < baseX || tree.x() >= baseX + 16
                        || tree.z() < baseZ || tree.z() >= baseZ + 16) {
                    continue;
                }
                int[] spot = ground.get(column(tree.x(), tree.z()));
                if (spot == null || voidEdge(spot[0], spot[1], spot[2])) {
                    continue;
                }
                plant(tree.species(), tree.hero(), tree.seed(), spot);
            }
        }
        growUndergrowth();
    }

    /**
     * Lays the crystal undergrowth of every tree committed since the last
     * call, after all of them stand, so a drift never takes a block a tree
     * of the same chunk would need.
     */
    void growUndergrowth() {
        for (Committed tree : committed) {
            undergrowth.drift(tree.species(), tree.hero(), tree.spot(), tree.foot());
        }
        committed.clear();
    }

    private static long column(int x, int z) {
        return ((long) x << 32) | (z & 0xFFFFFFFFL);
    }

    /** Plants one tree at {@code spot}, ignoring the layout (previews and tests). */
    Species plantOne(Species species, boolean hero, long treeSeed, int[] spot) {
        return plant(species, hero, treeSeed, spot);
    }

    /**
     * Plans the tree in full and writes it only if every block fits; if not,
     * tries it smaller. Returns the kind grown, or null.
     */
    private Species plant(Species species, boolean hero, long treeSeed, int[] spot) {
        if (!clearAbove(spot)) {
            return null;
        }
        for (double scale : SCALES) {
            Random random = new Random(treeSeed);
            TreeShape shape = switch (species) {
                case BROAD -> TreeShape.broad(random, hero, scale);
                case SPIRE -> TreeShape.spire(random, hero, scale);
                case YOUNG -> TreeShape.young(random, scale);
                case DEAD -> TreeShape.dead(random, scale);
                case FALLEN -> TreeShape.fallen(random, scale);
            };
            Plan plan = place(shape, species, spot, random);
            if (plan.clipped) {
                continue;
            }
            plan.prune();
            if (plan.blocks.isEmpty()) {
                return null;
            }
            plan.commit();
            shed(shape, spot, treeSeed);
            List<int[]> foot = new ArrayList<>();
            for (TreeShape.Voxel v : shape.voxels()) {
                if (v.y() == 1 && part(v.role(), species).solid) {
                    foot.add(new int[] {v.x(), v.z()});
                }
            }
            committed.add(new Committed(species, hero, spot, foot));
            grown.merge(species, 1, Integer::sum);
            return species;
        }
        return null;
    }

    /** The trunk's own column must be open for two blocks above the ground. */
    private boolean clearAbove(int[] spot) {
        for (int dy = 1; dy <= 2; dy++) {
            if (!canvas.inBounds(spot[0], spot[1] + dy, spot[2]) || !canvas.isAir(spot[0], spot[1] + dy, spot[2])) {
                return false;
            }
        }
        return true;
    }

    /** One block per role and species: never chosen per block. */
    private static Part part(TreeShape.Role role, Species species) {
        return switch (role) {
            case WOOD -> species == Species.DEAD ? Part.BLACKSTONE : Part.DEEPSLATE;
            case CROWN, PRISM -> Part.AMETHYST;
            case BUDDING -> Part.BUDDING;
            case LIGHT -> Part.PEARL_LIGHT;
            case CLUSTER -> Part.CLUSTER;
            case ROD -> Part.END_ROD;
            case BASE -> Part.CALCITE;
        };
    }

    /**
     * Turns a shape into planned blocks at {@code spot}: only into air, the
     * lowest layer standing on the ground (dips of up to three blocks under
     * it are filled with the same block), crystals only on solid support.
     * Then a few crystals at the tree's foot.
     */
    private Plan place(TreeShape shape, Species species, int[] spot, Random random) {
        Plan plan = new Plan();
        List<TreeShape.Voxel> attached = new ArrayList<>();
        for (TreeShape.Voxel v : shape.voxels()) {
            Part part = part(v.role(), species);
            if (part.attached()) {
                attached.add(v);
                continue;
            }
            int x = spot[0] + v.x();
            int y = spot[1] + v.y();
            int z = spot[2] + v.z();
            if (v.y() == 1 && !plan.footing(x, spot[1], z, part)) {
                continue;
            }
            plan.put(x, y, z, part, v.axis());
        }
        for (TreeShape.Voxel v : attached) {
            plan.put(spot[0] + v.x(), spot[1] + v.y(), spot[2] + v.z(), part(v.role(), species), Face.UP);
        }
        foot(plan, shape, species, spot, random);
        return plan;
    }

    /**
     * Crystals on the ground at the tree's foot, where shards would fall:
     * 3-5 around a broad trunk, 1-2 around a young one, 2-4 around a spire's
     * base ring, each on solid ground and at least three blocks from the
     * others.
     */
    private void foot(Plan plan, TreeShape shape, Species species, int[] spot, Random random) {
        int count;
        double from;
        double to;
        switch (species) {
            case BROAD -> { count = 3 + random.nextInt(3); from = 2.5; to = 4.5; }
            case YOUNG -> { count = 1 + random.nextInt(2); from = 1.5; to = 3; }
            case SPIRE -> { count = 2 + random.nextInt(3); from = 3; to = 5; }
            default -> { return; }
        }
        double cx = spot[0] + (species == Species.YOUNG ? 0.5 : 1.0);
        double cz = spot[2] + (species == Species.YOUNG ? 0.5 : 1.0);
        List<int[]> placed = new ArrayList<>();
        for (int k = 0; k < count * 4 && placed.size() < count; k++) {
            double a = random.nextDouble() * Math.PI * 2;
            double d = from + random.nextDouble() * (to - from);
            int x = (int) Math.floor(cx + Math.cos(a) * d);
            int z = (int) Math.floor(cz + Math.sin(a) * d);
            boolean near = false;
            for (int[] p : placed) {
                near |= Math.abs(p[0] - x) + Math.abs(p[1] - z) < 3;
            }
            if (near) {
                continue;
            }
            for (int g = spot[1] + 1; g >= spot[1] - 2; g--) {
                if (!canvas.inBounds(x, g + 1, z)) {
                    break;
                }
                if (plan.solidAt(x, g, z) && plan.free(x, g + 1, z)) {
                    double roll = GroundCover.hash(seed ^ FOOT_SALT, x, z);
                    plan.put(x, g + 1, z, roll < 0.3 ? Part.CLUSTER : roll < 0.65 ? Part.LARGE_BUD
                            : roll < 0.85 ? Part.MEDIUM_BUD : Part.SMALL_BUD, Face.UP);
                    placed.add(new int[] {x, z});
                    break;
                }
            }
        }
    }

    /**
     * The shed under a committed crown: bare end stone under the middle of
     * each lobe turns to amethyst, in patches frayed by a 4-block noise and
     * thinning towards the lobe's rim, like petals under a cherry tree. The
     * floor's only accent, laid where the crystal above explains it.
     */
    private void shed(TreeShape shape, int[] spot, long treeSeed) {
        Map<Long, Double> cover = new HashMap<>();
        for (TreeShape.Lobe lobe : shape.lobes) {
            double cx = spot[0] + lobe.x();
            double cz = spot[2] + lobe.z();
            double reach = Math.max(lobe.rx(), lobe.rz()) * 0.85;
            for (int x = (int) Math.floor(cx - reach); x <= (int) Math.floor(cx + reach); x++) {
                for (int z = (int) Math.floor(cz - reach); z <= (int) Math.floor(cz + reach); z++) {
                    double d = Math.hypot(x + 0.5 - cx, z + 0.5 - cz) / reach;
                    if (d < 1) {
                        cover.merge(column(x, z), 1 - d * d, Math::max);
                    }
                }
            }
        }
        for (Map.Entry<Long, Double> e : cover.entrySet()) {
            int x = (int) (e.getKey() >> 32);
            int z = e.getKey().intValue();
            double n = GroundCover.noise(seed ^ SHADE_SALT, x / 4.0, z / 4.0);
            if (n > 0.15 + 0.55 * e.getValue()) {
                continue;
            }
            for (int y = spot[1] + 3; y >= spot[1] - 4; y--) {
                if (!canvas.inBounds(x, y, z)) {
                    break;
                }
                if (!canvas.isAir(x, y, z)) {
                    if (canvas.inBounds(x, y + 1, z) && canvas.isAir(x, y + 1, z)) {
                        canvas.ground(x, y, z, Part.AMETHYST);
                    }
                    break;
                }
            }
        }
    }

    // ---------------------------------------------------------------- chorus

    /**
     * Removes vanilla chorus plants from the forest, whole: every chorus
     * plant reaching into the chunk or {@value #CHORUS_MARGIN} blocks around
     * it is flood-filled and turned to air if all of it lies inside the
     * canvas and its roots stand in forest chunks. A plant rooted outside the
     * forest, or one the canvas cannot see entirely, is left as it is, so no
     * part of a plant is ever left floating.
     */
    public void clearChorus(int chunkX, int chunkZ, int minY, int maxY) {
        Set<Long> seen = new HashSet<>();
        int baseX = chunkX << 4;
        int baseZ = chunkZ << 4;
        for (int x = baseX - CHORUS_MARGIN; x < baseX + 16 + CHORUS_MARGIN; x++) {
            for (int z = baseZ - CHORUS_MARGIN; z < baseZ + 16 + CHORUS_MARGIN; z++) {
                final int cx = x;
                final int cz = z;
                if (!canvas.inBounds(x, minY, z)) {
                    continue;
                }
                int top = ColumnScan.top(minY, maxY, SCAN_STRIDE,
                        at -> canvas.inBounds(cx, at, cz) && !canvas.isAir(cx, at, cz));
                if (top != ColumnScan.NONE && canvas.isChorus(x, top, z) && !seen.contains(key(x, top, z))) {
                    removePlant(x, top, z, seen);
                }
            }
        }
    }

    private static long key(int x, int y, int z) {
        return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | (y & 0xFFF);
    }

    private void removePlant(int x0, int y0, int z0, Set<Long> seen) {
        List<int[]> plant = new ArrayList<>();
        ArrayDeque<int[]> queue = new ArrayDeque<>();
        seen.add(key(x0, y0, z0));
        queue.add(new int[] {x0, y0, z0});
        boolean whole = true;
        boolean forest = true;
        while (!queue.isEmpty()) {
            int[] p = queue.poll();
            plant.add(p);
            for (Face face : Face.values()) {
                int x = p[0] + face.dx;
                int y = p[1] + face.dy;
                int z = p[2] + face.dz;
                if (!canvas.inBounds(x, y, z)) {
                    whole = false;
                    continue;
                }
                if (canvas.isChorus(x, y, z)) {
                    if (seen.add(key(x, y, z))) {
                        queue.add(new int[] {x, y, z});
                    }
                } else if (face == Face.DOWN && canvas.isSolid(x, y, z)
                        && !canvas.isForestChunk(seed, x >> 4, z >> 4)) {
                    forest = false;
                }
            }
        }
        if (!whole || !forest) {
            return;
        }
        for (int[] p : plant) {
            canvas.clear(p[0], p[1], p[2]);
            chorusCleared++;
        }
    }

    // ------------------------------------------------------------------ rules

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

    /** Smooth 3D value noise in 0..1, used for the low-frequency wobble of crown shells. */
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
        final Map<Long, int[]> blocks = new LinkedHashMap<>();
        /** A block of the tree would fall outside the canvas. */
        boolean clipped;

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
         * Makes sure a block at {@code y + 1} stands on something: true if
         * {@code (x, y, z)} is solid, or once the air under it is filled with
         * {@code fill} down to solid ground at most three blocks lower.
         */
        boolean footing(int x, int y, int z, Part fill) {
            if (!canvas.inBounds(x, y, z)) {
                clipped = true;
                return false;
            }
            if (solidAt(x, y, z)) {
                return true;
            }
            for (int d = y - 1; d >= y - 3; d--) {
                if (!canvas.inBounds(x, d, z)) {
                    return false;
                }
                if (solidAt(x, d, z)) {
                    for (int f = d + 1; f <= y; f++) {
                        if (!free(x, f, z)) {
                            return false;
                        }
                        put(x, f, z, fill, Face.UP);
                    }
                    return true;
                }
            }
            return false;
        }

        /**
         * Drops solid blocks that do not connect (through faces, edges or
         * corners) to anything already solid in the world, such as a limb cut
         * off by a neighbour, then any crystal that lost its support.
         */
        void prune() {
            Part[] parts = Part.values();
            ArrayDeque<int[]> queue = new ArrayDeque<>();
            Set<Long> reached = new HashSet<>();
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
