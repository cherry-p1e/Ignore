package violetarchive.world.frost;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import violetarchive.world.forest.GroundCover;

/**
 * The frozen underside of an outer island, as pure geometry over a
 * {@link Canvas}. Design (story first):
 *
 * <p><b>Story.</b> The undersides of some outer islands have faced the void
 * for ages without a single ray of light. The cold of the void crept up into
 * the stone: a frost crust grips the belly, meltwater from the island's slow
 * warmth drips and freezes into spikes as tall as towers, and where the stone
 * stays warm enough the crust thaws and pale and brown fungi hang from it like
 * lanterns.
 *
 * <p><b>Landform.</b> Inverted: the "ground" is the island's belly. Every
 * downward face gets a crust; the lower flanks are rimed, fading upward (snow,
 * then calcite specks) so the lit top keeps its own look; the top two blocks
 * of a column are never touched.
 *
 * <p><b>Palette (roles).</b> Primary: snow block (the crust, lightest value).
 * Secondary: packed ice (spike bodies, crust patches). Accent: blue ice (veins
 * in the crust, streaks down the spikes, the darkest ice), light-blue and white
 * glass for translucent tips, calcite for rime specks and small crystal drips.
 * Warm counter-accent: brown and pale mushroom caps with pore-textured gills
 * underneath, on thawed end stone. Lights, all End-native and none of them
 * melting ice (packed and blue ice never melt): an end rod drip under the tip
 * of most hero spikes, a pearlescent froglight frozen behind a glass band in
 * some heroes, and a froglight glowing in the bell of big fungi.
 *
 * <p><b>Hero feature.</b> Hero spikes, 16-30 blocks long (at
 * {@code spike-length} 1.0), radius 2.6-4, leaning, tapering, hanging from the
 * lowest point of the belly near their site, one per cluster, ringed by medium
 * spikes (7-14) and small drips (2-6). Along the rim a fringe of short icicles
 * in runs and gaps shows from the island edge above.
 *
 * <p><b>Distance tiers.</b> Far: white belly with blue spike silhouettes and a
 * few points of light under the island. Mid: clusters (hero + mediums), dark
 * thawed colonies with mushroom caps, crust veins. Close: streaks and glass
 * tips, pores under the caps, the light frozen inside a hero.
 *
 * <p>Everything comes from the seed and block positions: formations sit on
 * jittered global grids (one candidate per grid cell), so a chunk plants only
 * the sites inside it and neighbouring chunks agree on what is near their
 * border. Formations are planned in full first; if any block would fall
 * outside the canvas they are planned again smaller, and otherwise skipped.
 * Writes only replace air, except the crust, which only replaces end stone.
 */
public final class FrostGrower {
    /** Blocks the grower places. */
    public enum Part {
        SNOW, PACKED_ICE, BLUE_ICE, CALCITE, WHITE_GLASS, LIGHT_BLUE_GLASS,
        /** Points down (hangs from the block above). */
        END_ROD,
        STEM, BROWN_CAP, BROWN_GILLS, PALE_CAP, PALE_GILLS, PEARL_LIGHT;

        public boolean ice() {
            return this == SNOW || this == PACKED_ICE || this == BLUE_ICE || this == WHITE_GLASS
                    || this == LIGHT_BLUE_GLASS || this == CALCITE;
        }

        public boolean fungus() {
            return this == STEM || this == BROWN_CAP || this == BROWN_GILLS || this == PALE_CAP || this == PALE_GILLS;
        }
    }

    /** What was grown, for tests and admin output. */
    public enum Formation { CRUST, RIME, FRINGE, HERO, MEDIUM, SMALL, CRYSTAL, BIG_FUNGUS, FUNGUS, SMALL_FUNGUS }

    public enum Species { BROWN, PALE }

    /** The world as the grower sees it; all coordinates are absolute. */
    public interface Canvas {
        boolean inBounds(int x, int y, int z);

        boolean isAir(int x, int y, int z);

        /** True for plain end stone, the only block the crust replaces. */
        boolean isEndStone(int x, int y, int z);

        void set(int x, int y, int z, Part part);
    }

    // Grids: cell size and jitter (blocks).
    static final int HERO_GRID = 28;
    static final int HERO_JITTER = 8;
    static final int MEDIUM_GRID = 8;
    static final int MEDIUM_JITTER = 2;
    static final int SMALL_GRID = 4;
    static final int SMALL_JITTER = 1;
    static final int FUNGUS_GRID = 6;
    static final int FUNGUS_JITTER = 2;
    /** A hero searches this far from its site for the lowest point of the belly. */
    static final int DRIP_SEARCH = 3;
    /** Ceiling search when a root is joined to an uneven belly. */
    static final int ROOT_REACH = 6;

    private static final long HERO_SALT = 0x3C6EF372FE94F82BL;
    private static final long MEDIUM_SALT = 0xA54FF53A5F1D36F1L;
    private static final long SMALL_SALT = 0x510E527FADE682D1L;
    private static final long FUNGUS_SALT = 0x9B05688C2B3E6C1FL;
    private static final long DENSITY_SALT = 0x1F83D9ABFB41BD6BL;
    private static final long COLONY_SALT = 0x5BE0CD19137E2179L;
    private static final long COVER_SALT = 0x243F6A8885A308D3L;
    private static final long VEIN_SALT = 0x13198A2E03707344L;
    private static final long PACK_SALT = 0xA4093822299F31D0L;
    private static final long FLANK_SALT = 0x082EFA98EC4E6C89L;
    private static final long FRINGE_SALT = 0x452821E638D01377L;
    private static final long PICK_SALT = 0xBE5466CF34E90C6CL;

    private final Canvas canvas;
    private final long seed;
    private final FrostNoise noise;
    private final FrostTuning tuning;
    private final int minY;
    private final Map<Formation, Integer> grown = new EnumMap<>(Formation.class);
    private final List<int[]> heroes = new ArrayList<>();
    private final List<int[]> bigFungi = new ArrayList<>();

    public FrostGrower(Canvas canvas, FrostNoise noise, FrostTuning tuning, int minY) {
        this.canvas = canvas;
        this.noise = noise;
        this.seed = noise.seed();
        this.tuning = tuning;
        this.minY = minY;
    }

    public Map<Formation, Integer> grown() {
        return grown;
    }

    /** Anchors {x, y, z} of the hero spikes grown here (y = the underside they hang from). */
    public List<int[]> heroes() {
        return heroes;
    }

    /** Anchors {x, y, z} of the big fungi grown here. */
    public List<int[]> bigFungi() {
        return bigFungi;
    }

    private void count(Formation formation) {
        grown.merge(formation, 1, Integer::sum);
    }

    // ------------------------------------------------------------------
    // Whole chunk
    // ------------------------------------------------------------------

    /** Crust, rime, fringe, spikes and fungi for one chunk. {@code u} must cover the chunk plus a margin. */
    public void decorate(int chunkX, int chunkZ, Underside u) {
        int baseX = chunkX << 4;
        int baseZ = chunkZ << 4;
        crust(baseX, baseZ, u);
        fringe(baseX, baseZ, u);
        heroes(baseX, baseZ, u);
        mediums(baseX, baseZ, u);
        smalls(baseX, baseZ, u);
        if (tuning.fungi()) {
            fungi(baseX, baseZ, u);
        }
    }

    // ------------------------------------------------------------------
    // Fields (pure, seed based)
    // ------------------------------------------------------------------

    static double hash(long seed, long salt, int x, int z) {
        return GroundCover.hash(seed ^ salt, x, z);
    }

    /** How strongly hero spikes cluster here (a 64-block noise). */
    double heroDensity(int x, int z) {
        return FrostNoise.smooth((GroundCover.noise(seed ^ DENSITY_SALT, x / 64.0, z / 64.0) - 0.25) / 0.25);
    }

    /** Fungus colony strength 0..1 (a 30-block noise); spikes avoid colonies. 0 with fungi off. */
    public double colony(int x, int z) {
        if (!tuning.fungi()) {
            return 0;
        }
        double c = 0.8 * GroundCover.noise(seed ^ COLONY_SALT, x / 30.0, z / 30.0)
                + 0.2 * GroundCover.noise(seed ^ (COLONY_SALT * 3), x / 9.0, z / 9.0);
        return FrostNoise.smooth((c - 0.6) / 0.1);
    }

    /** Site of grid cell (i, j): {x, z}. */
    static int[] site(long seed, long salt, int grid, int jitter, int i, int j) {
        int span = jitter * 2 + 1;
        int jx = (int) (hash(seed, salt ^ 0x1L, i, j) * span) - jitter;
        int jz = (int) (hash(seed, salt ^ 0x2L, i, j) * span) - jitter;
        return new int[] {i * grid + grid / 2 + jx, j * grid + grid / 2 + jz};
    }

    private final Map<Long, Boolean> heroMemo = new HashMap<>();
    private final Map<Long, Boolean> mediumMemo = new HashMap<>();
    private final Map<Long, FungusSize> fungusMemo = new HashMap<>();

    private static long cell(int i, int j) {
        return ((long) i << 32) ^ (j & 0xFFFFFFFFL);
    }

    boolean heroCandidate(int i, int j) {
        return heroMemo.computeIfAbsent(cell(i, j), k -> heroCandidateUncached(i, j));
    }

    private boolean heroCandidateUncached(int i, int j) {
        int[] s = site(seed, HERO_SALT, HERO_GRID, HERO_JITTER, i, j);
        double p = 0.8 * noise.intensity(s[0], s[1]) * heroDensity(s[0], s[1]) * (1 - colony(s[0], s[1]))
                * tuning.spikeDensity();
        return hash(seed, HERO_SALT, i, j) < p;
    }

    /** Distance from (x, z) to the nearest hero candidate site within {@code radius}, or +inf. */
    double nearestHero(int x, int z, double radius) {
        return nearest(x, z, radius, HERO_GRID, HERO_JITTER, HERO_SALT, this::heroCandidate);
    }

    boolean mediumCandidate(int i, int j) {
        return mediumMemo.computeIfAbsent(cell(i, j), k -> mediumCandidateUncached(i, j));
    }

    private boolean mediumCandidateUncached(int i, int j) {
        int[] s = site(seed, MEDIUM_SALT, MEDIUM_GRID, MEDIUM_JITTER, i, j);
        double hero = nearestHero(s[0], s[1], 18);
        if (hero < 4.5) {
            return false;
        }
        double near = Double.isInfinite(hero) ? 0 : 1 - hero / 18;
        double p = noise.intensity(s[0], s[1]) * (0.1 + 0.6 * near) * (1 - colony(s[0], s[1]))
                * tuning.spikeDensity();
        return hash(seed, MEDIUM_SALT, i, j) < p;
    }

    boolean smallCandidate(int i, int j) {
        int[] s = site(seed, SMALL_SALT, SMALL_GRID, SMALL_JITTER, i, j);
        double hero = nearestHero(s[0], s[1], 14);
        if (hero < 4.5) {
            return false;
        }
        double medium = nearest(s[0], s[1], 8, MEDIUM_GRID, MEDIUM_JITTER, MEDIUM_SALT, this::mediumCandidate);
        if (medium < 2.3) {
            return false;
        }
        double near = Math.max(Double.isInfinite(hero) ? 0 : 1 - hero / 14,
                Double.isInfinite(medium) ? 0 : 1 - medium / 8);
        double p = noise.intensity(s[0], s[1]) * (0.04 + 0.5 * near) * (1 - colony(s[0], s[1]))
                * tuning.spikeDensity();
        return hash(seed, SMALL_SALT, i, j) < p;
    }

    /** Fungus size at a grid cell, or null when no fungus grows there. */
    FungusSize fungusCandidate(int i, int j) {
        long key = cell(i, j);
        if (fungusMemo.containsKey(key)) {
            return fungusMemo.get(key);
        }
        FungusSize size = fungusCandidateUncached(i, j);
        fungusMemo.put(key, size);
        return size;
    }

    private FungusSize fungusCandidateUncached(int i, int j) {
        if (!tuning.fungi()) {
            return null;
        }
        int[] s = site(seed, FUNGUS_SALT, FUNGUS_GRID, FUNGUS_JITTER, i, j);
        double intensity = noise.intensity(s[0], s[1]);
        if (intensity < 0.15) {
            return null;
        }
        double c = colony(s[0], s[1]);
        if (hash(seed, FUNGUS_SALT, i, j) >= c * 0.85 * tuning.fungusDensity()) {
            return null;
        }
        double roll = hash(seed, FUNGUS_SALT ^ 0x7L, i, j);
        // Old, big fungi at the heart of a colony, young ones at its edge; big ones keep 8+ apart.
        if (c > 0.7 && (i & 1) == 0 && (j & 1) == 0 && roll < 0.6) {
            return FungusSize.BIG;
        }
        if (c > 0.35 && roll < 0.55) {
            return FungusSize.MEDIUM;
        }
        return FungusSize.SMALL;
    }

    enum FungusSize { BIG, MEDIUM, SMALL }

    /** Species by colony: drifts of one kind, with a few strays. */
    Species species(int x, int z, int i, int j) {
        boolean pale = GroundCover.noise(seed ^ (COLONY_SALT * 7), x / 40.0, z / 40.0) > 0.52;
        if (hash(seed, FUNGUS_SALT ^ 0x9L, i, j) < 0.15) {
            pale = !pale;
        }
        return pale ? Species.PALE : Species.BROWN;
    }

    /** 0 = frozen, 1 = thawed: the warm stone around big and medium fungi stays bare. */
    double thaw(int x, int z) {
        if (!tuning.fungi()) {
            return 0;
        }
        double best = 0;
        int ci = Math.floorDiv(x, FUNGUS_GRID);
        int cj = Math.floorDiv(z, FUNGUS_GRID);
        for (int i = ci - 1; i <= ci + 1; i++) {
            for (int j = cj - 1; j <= cj + 1; j++) {
                int[] s = site(seed, FUNGUS_SALT, FUNGUS_GRID, FUNGUS_JITTER, i, j);
                double d = Math.hypot(s[0] - x, s[1] - z);
                if (d > 5.5) {
                    continue;
                }
                FungusSize size = fungusCandidate(i, j);
                if (size == null || size == FungusSize.SMALL) {
                    continue;
                }
                double r = size == FungusSize.BIG ? 3.6 : 2.2;
                best = Math.max(best, 1 - FrostNoise.smooth((d - r) / 1.6));
            }
        }
        return best;
    }

    private interface Candidate {
        boolean at(int i, int j);
    }

    private double nearest(int x, int z, double radius, int grid, int jitter, long salt, Candidate test) {
        int reach = (int) Math.ceil((radius + jitter) / grid) + 1;
        int ci = Math.floorDiv(x, grid);
        int cj = Math.floorDiv(z, grid);
        double best = Double.POSITIVE_INFINITY;
        for (int i = ci - reach; i <= ci + reach; i++) {
            for (int j = cj - reach; j <= cj + reach; j++) {
                int[] s = site(seed, salt, grid, jitter, i, j);
                double d = Math.hypot(s[0] - x, s[1] - z);
                if (d <= radius && d < best && test.at(i, j)) {
                    best = d;
                }
            }
        }
        return best;
    }

    // ------------------------------------------------------------------
    // Crust and rime
    // ------------------------------------------------------------------

    /** Crust block for a downward face: snow with packed-ice patches and thin blue-ice veins. */
    Part crustMaterial(int x, int z) {
        double vein = Math.abs(GroundCover.noise(seed ^ VEIN_SALT, x / 16.0, z / 16.0) - 0.5);
        if (vein < 0.028) {
            return Part.BLUE_ICE;
        }
        if (GroundCover.noise(seed ^ PACK_SALT, x / 9.0, z / 9.0) > 0.66) {
            return Part.PACKED_ICE;
        }
        return Part.SNOW;
    }

    /**
     * The cold deepens with depth under the island's surface (the highest
     * top nearby, see {@link Underside#surface}): frost is complete from
     * {@link #FROST_DEPTH} blocks below it and fades to nothing
     * {@link #CLEAN_DEPTH} blocks below it, so the lit top and the upper
     * flank keep their own look. Independently, nothing within
     * {@link #CLEAN_DEPTH} blocks of a column's own top is ever touched.
     */
    double depthFrost(int top, int y) {
        return FrostNoise.smooth((top - y - CLEAN_DEPTH) / (double) (FROST_DEPTH - CLEAN_DEPTH));
    }

    static final int CLEAN_DEPTH = 3;
    static final int FROST_DEPTH = 15;

    private void crust(int baseX, int baseZ, Underside u) {
        for (int x = baseX; x < baseX + 16; x++) {
            for (int z = baseZ; z < baseZ + 16; z++) {
                if (!u.island(x, z)) {
                    continue;
                }
                double intensity = noise.intensity(x, z);
                if (intensity <= 0) {
                    continue;
                }
                int bottom = u.bottom(x, z);
                int top = u.top(x, z);
                int surface = Math.max(top, u.surface(x, z));
                double thaw = thaw(x, z);
                // Downward face: crust in noise patches that close up as the frost gets stronger.
                double p = intensity * depthFrost(surface, bottom);
                double cover = GroundCover.noise(seed ^ COVER_SALT, x / 5.0, z / 5.0);
                if (bottom <= top - 2 && cover < 0.92 * p && hash(seed, COVER_SALT, x, z) >= thaw
                        && canvas.inBounds(x, bottom, z) && canvas.isEndStone(x, bottom, z)) {
                    canvas.set(x, bottom, z, crustMaterial(x, z));
                    count(Formation.CRUST);
                }
                rime(u, x, z, bottom, top, surface, intensity, thaw);
            }
        }
    }

    /**
     * Hoarfrost on side faces that look into the air under the island: the
     * risers between the belly's steps and the outer flank. Faces that look
     * onto the island's top (above a neighbour's top) are never touched.
     */
    private void rime(Underside u, int x, int z, int bottom, int top, int surface, double intensity, double thaw) {
        int[][] sides = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        int last = Integer.MIN_VALUE;
        int[] below = new int[4];
        for (int k = 0; k < 4; k++) {
            int nx = x + sides[k][0];
            int nz = z + sides[k][1];
            below[k] = u.island(nx, nz) ? u.bottom(nx, nz) - 1 : top;
            last = Math.max(last, below[k]);
        }
        last = Math.min(last, top - CLEAN_DEPTH);
        for (int y = bottom + 1; y <= last; y++) {
            boolean exposed = false;
            for (int k = 0; k < 4 && !exposed; k++) {
                exposed = y <= below[k] && air(x + sides[k][0], y, z + sides[k][1]);
            }
            if (!exposed || !canvas.isEndStone(x, y, z)) {
                continue;
            }
            double p = intensity * depthFrost(surface, y) * (1 - thaw);
            double n = GroundCover.noise(seed ^ FLANK_SALT, (x + 0.6 * y) / 4.0, (z - 0.6 * y) / 4.0);
            if (n >= 0.84 * p) {
                continue;
            }
            int depth = surface - y;
            Part part = depth < 7 ? (hash(seed, FLANK_SALT, x * 31 + y, z) < 0.5 ? Part.CALCITE : Part.SNOW)
                    : depth < 10 ? Part.SNOW : crustMaterial(x + y, z - y);
            canvas.set(x, y, z, part);
            count(Formation.RIME);
        }
    }

    private boolean air(int x, int y, int z) {
        return canvas.inBounds(x, y, z) && canvas.isAir(x, y, z);
    }

    // ------------------------------------------------------------------
    // Planning
    // ------------------------------------------------------------------

    /** Blocks of one formation before they are written. */
    static final class Plan {
        final List<int[]> blocks = new ArrayList<>();
        private final Map<Long, Integer> index = new HashMap<>();
        boolean outside;

        static long key(int x, int y, int z) {
            return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | (y & 0xFFF);
        }

        void add(int x, int y, int z, Part part) {
            Integer at = index.get(key(x, y, z));
            if (at != null) {
                blocks.get(at)[3] = part.ordinal();
                return;
            }
            index.put(key(x, y, z), blocks.size());
            blocks.add(new int[] {x, y, z, part.ordinal()});
        }

        boolean has(int x, int y, int z) {
            return index.containsKey(key(x, y, z));
        }

        Part part(int x, int y, int z) {
            Integer at = index.get(key(x, y, z));
            return at == null ? null : Part.values()[blocks.get(at)[3]];
        }
    }

    /** True if every block is on the canvas; writes the plan's blocks that land on air. */
    private boolean commit(Plan plan) {
        if (plan == null || plan.outside || plan.blocks.isEmpty()) {
            return false;
        }
        for (int[] b : plan.blocks) {
            if (!canvas.inBounds(b[0], b[1], b[2])) {
                return false;
            }
        }
        Part[] parts = Part.values();
        for (int[] b : plan.blocks) {
            if (canvas.isAir(b[0], b[1], b[2])) {
                canvas.set(b[0], b[1], b[2], parts[b[3]]);
            }
        }
        return true;
    }

    /**
     * Blocks a formation may hang down from (x, y, z), up to {@code max}:
     * all the air down to the world floor, or the air minus three blocks of
     * clearance above anything underneath (another island, the canvas edge).
     */
    private int room(int x, int y, int z, int max) {
        int gap = 0;
        while (gap < max) {
            int at = y - gap;
            if (at < minY) {
                return gap;
            }
            if (!canvas.inBounds(x, at, z) || !canvas.isAir(x, at, z)) {
                return Math.max(0, gap - 3);
            }
            gap++;
        }
        return gap;
    }

    /**
     * Joins a root block to an uneven ceiling: fills air above it up to the
     * first non-air within {@link #ROOT_REACH}; nothing if there is none.
     */
    private void root(Plan plan, int x, int y, int z, Part part) {
        for (int up = 1; up <= ROOT_REACH; up++) {
            int at = y + up;
            if (!canvas.inBounds(x, at, z)) {
                plan.outside = true;
                return;
            }
            if (plan.has(x, at, z) || !canvas.isAir(x, at, z)) {
                for (int k = 1; k < up; k++) {
                    plan.add(x, y + k, z, part);
                }
                return;
            }
        }
    }

    // ------------------------------------------------------------------
    // Spikes
    // ------------------------------------------------------------------

    enum Spike {
        //      min len, len range, r0 min, r0 range, taper k min, k range, max lean, collar, glass from
        HERO(16, 14, 3.0, 1.4, 1.2, 0.35, 0.16, 0.10, 0.80),
        MEDIUM(7, 7, 1.4, 0.9, 1.1, 0.3, 0.12, 0.12, 0.72),
        SMALL(2, 4, 0.55, 0.55, 1.0, 0.3, 0.08, 0.0, 0.6),
        FRINGE(1, 3, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 0.5);

        final int minLength;
        final int lengthRange;
        final double radius;
        final double radiusRange;
        final double taper;
        final double taperRange;
        final double lean;
        final double collar;
        final double glassFrom;

        Spike(int minLength, int lengthRange, double radius, double radiusRange, double taper, double taperRange,
              double lean, double collar, double glassFrom) {
            this.minLength = minLength;
            this.lengthRange = lengthRange;
            this.radius = radius;
            this.radiusRange = radiusRange;
            this.taper = taper;
            this.taperRange = taperRange;
            this.lean = lean;
            this.collar = collar;
            this.glassFrom = glassFrom;
        }
    }

    private void heroes(int baseX, int baseZ, Underside u) {
        int i0 = Math.floorDiv(baseX - HERO_JITTER - HERO_GRID, HERO_GRID);
        int j0 = Math.floorDiv(baseZ - HERO_JITTER - HERO_GRID, HERO_GRID);
        for (int i = i0; i <= i0 + 3; i++) {
            for (int j = j0; j <= j0 + 3; j++) {
                int[] s = site(seed, HERO_SALT, HERO_GRID, HERO_JITTER, i, j);
                if (!inChunk(s, baseX, baseZ) || !heroCandidate(i, j)) {
                    continue;
                }
                int[] drip = lowestNear(u, s[0], s[1]);
                if (drip == null || u.rim(drip[0], drip[1]) < 6 || u.thickness(drip[0], drip[1]) < 8) {
                    continue;
                }
                long h = (long) (hash(seed, PICK_SALT, i, j) * Long.MAX_VALUE);
                if (growSpike(Spike.HERO, drip[0], drip[1], u.bottom(drip[0], drip[1]), h)) {
                    count(Formation.HERO);
                    heroes.add(new int[] {drip[0], u.bottom(drip[0], drip[1]), drip[1]});
                } else if (growSpike(Spike.MEDIUM, drip[0], drip[1], u.bottom(drip[0], drip[1]), h)) {
                    count(Formation.MEDIUM);
                }
            }
        }
    }

    /**
     * Where a hero hangs near its site: meltwater runs down the belly and
     * freezes at the lowest point within {@link #DRIP_SEARCH}, unless that
     * point is so close to the world floor that the spike would be a stub;
     * then the column with the most room below is used.
     */
    private int[] lowestNear(Underside u, int x, int z) {
        int[] lowest = null;
        int[] highest = null;
        int low = Integer.MAX_VALUE;
        int high = Integer.MIN_VALUE;
        for (int dx = -DRIP_SEARCH; dx <= DRIP_SEARCH; dx++) {
            for (int dz = -DRIP_SEARCH; dz <= DRIP_SEARCH; dz++) {
                if (dx * dx + dz * dz > DRIP_SEARCH * DRIP_SEARCH || !u.island(x + dx, z + dz)) {
                    continue;
                }
                int b = u.bottom(x + dx, z + dz);
                if (b - minY >= HERO_ROOM && b < low) {
                    low = b;
                    lowest = new int[] {x + dx, z + dz};
                }
                if (b > high) {
                    high = b;
                    highest = new int[] {x + dx, z + dz};
                }
            }
        }
        return lowest != null ? lowest : highest;
    }

    /** A hero prefers at least this much air under its root. */
    static final int HERO_ROOM = 18;

    private void mediums(int baseX, int baseZ, Underside u) {
        int i0 = Math.floorDiv(baseX, MEDIUM_GRID) - 1;
        int j0 = Math.floorDiv(baseZ, MEDIUM_GRID) - 1;
        for (int i = i0; i <= i0 + 3; i++) {
            for (int j = j0; j <= j0 + 3; j++) {
                int[] s = site(seed, MEDIUM_SALT, MEDIUM_GRID, MEDIUM_JITTER, i, j);
                if (!inChunk(s, baseX, baseZ) || !u.island(s[0], s[1]) || u.rim(s[0], s[1]) < 3
                        || u.thickness(s[0], s[1]) < 5 || !mediumCandidate(i, j)) {
                    continue;
                }
                long h = (long) (hash(seed, PICK_SALT ^ 0x11L, i, j) * Long.MAX_VALUE);
                if (growSpike(Spike.MEDIUM, s[0], s[1], u.bottom(s[0], s[1]), h)) {
                    count(Formation.MEDIUM);
                }
            }
        }
    }

    private void smalls(int baseX, int baseZ, Underside u) {
        int i0 = Math.floorDiv(baseX, SMALL_GRID) - 1;
        int j0 = Math.floorDiv(baseZ, SMALL_GRID) - 1;
        for (int i = i0; i <= i0 + 5; i++) {
            for (int j = j0; j <= j0 + 5; j++) {
                int[] s = site(seed, SMALL_SALT, SMALL_GRID, SMALL_JITTER, i, j);
                if (!inChunk(s, baseX, baseZ) || !u.island(s[0], s[1]) || u.rim(s[0], s[1]) < 2
                        || u.thickness(s[0], s[1]) < 3 || !smallCandidate(i, j)) {
                    continue;
                }
                long h = (long) (hash(seed, PICK_SALT ^ 0x22L, i, j) * Long.MAX_VALUE);
                // A negative seed makes a small spike a calcite-and-glass crystal drip.
                boolean crystal = new Random(h).nextDouble() < 0.4;
                if (growSpike(Spike.SMALL, s[0], s[1], u.bottom(s[0], s[1]), crystal ? ~h : h)) {
                    count(crystal ? Formation.CRYSTAL : Formation.SMALL);
                }
            }
        }
    }

    private void fringe(int baseX, int baseZ, Underside u) {
        for (int x = baseX; x < baseX + 16; x++) {
            for (int z = baseZ; z < baseZ + 16; z++) {
                if (u.rim(x, z) != 1) {
                    continue;
                }
                double intensity = noise.intensity(x, z);
                if (intensity < 0.25) {
                    continue;
                }
                double run = GroundCover.noise(seed ^ FRINGE_SALT, x / 5.0, z / 5.0);
                if (run < 0.48 || hash(seed, FRINGE_SALT, x, z) >= 0.6 * intensity * Math.min(1, tuning.spikeDensity())) {
                    continue;
                }
                long h = (long) (hash(seed, FRINGE_SALT ^ 0x5L, x, z) * Long.MAX_VALUE);
                if (growSpike(Spike.FRINGE, x, z, u.bottom(x, z), run > 0.68 ? h | 1L : h & ~1L)) {
                    count(Formation.FRINGE);
                }
            }
        }
    }

    private static boolean inChunk(int[] s, int baseX, int baseZ) {
        return s[0] >= baseX && s[0] < baseX + 16 && s[1] >= baseZ && s[1] < baseZ + 16;
    }

    /** Plans a spike, shrinks it if it does not fit, writes it. */
    boolean growSpike(Spike kind, int x, int z, int bottom, long h) {
        double[] scales = {1.0, 0.8, 0.64, 0.5};
        for (double scale : scales) {
            Plan plan = planSpike(kind, x, z, bottom, h, scale);
            if (plan == null) {
                return false;
            }
            if (!plan.blocks.isEmpty() && commit(plan)) {
                return true;
            }
        }
        return false;
    }

    /** Test/preview hook: one spike of a kind hanging from the column's bottom. */
    boolean plantSpike(String kind, int x, int z, int bottom, long h) {
        return growSpike(Spike.valueOf(kind), x, z, bottom, h);
    }

    Plan planSpike(Spike kind, int ax, int az, int bottom, long h, double scale) {
        Random rnd = new Random(h);
        boolean crystal = kind == Spike.SMALL && h < 0;
        double lengthScale = kind == Spike.FRINGE ? 1.0 : tuning.spikeLength();
        double intensity = noise.intensity(ax, az);
        int length = kind.minLength + rnd.nextInt(kind.lengthRange + 1);
        if (kind == Spike.FRINGE && (h & 1L) == 1L) {
            length += 2;
        }
        length = (int) Math.round(length * lengthScale * scale * (kind == Spike.HERO ? 0.7 + 0.3 * intensity : 1.0));
        double r0 = (kind.radius + rnd.nextDouble() * kind.radiusRange) * Math.sqrt(scale);
        double taper = kind.taper + rnd.nextDouble() * kind.taperRange;
        double leanAngle = rnd.nextDouble() * Math.PI * 2;
        double lean = kind.lean * (0.35 + 0.65 * rnd.nextDouble());
        double ratio = 0.72 + rnd.nextDouble() * 0.28;
        double axis = rnd.nextDouble() * Math.PI;
        double twist = rnd.nextDouble() * 2 - 1;
        long streakSeed = rnd.nextLong();
        boolean rod = kind == Spike.HERO && rnd.nextDouble() < 0.7;
        boolean trapped = kind == Spike.HERO && rnd.nextDouble() < 0.35;
        double wobbleSeed = rnd.nextDouble() * 1000;
        double lx = Math.cos(leanAngle) * lean;
        double lz = Math.sin(leanAngle) * lean;

        // Room below: down to the world floor, or three blocks above anything underneath.
        int need = length + (rod ? 1 : 0);
        int tipX = (int) Math.floor(ax + 0.5 + lx * length);
        int tipZ = (int) Math.floor(az + 0.5 + lz * length);
        int gap = Math.min(room(ax, bottom - 1, az, need), room(tipX, bottom - 1, tipZ, need));
        if (gap < need) {
            int room = gap - (rod ? 1 : 0);
            int floor = kind == Spike.HERO ? 10 : kind == Spike.MEDIUM ? 5 : 0;
            if (floor > 0 && room >= floor && scale == 1.0) {
                // Low belly: a shorter hero, but slimmed so it still reads as a spike, not a stub.
                length = room;
                r0 = Math.min(r0, length / 3.2);
            } else if ((kind == Spike.HERO || kind == Spike.MEDIUM) && room < length * 0.8) {
                // No stubby heroes: the caller plans it again smaller, radius and all.
                return scale > 0.55 ? new Plan() : null;
            }
            length = room;
        }
        if (length < Math.max(1, (int) Math.round(kind.minLength * 0.5))) {
            return null;
        }

        Plan plan = new Plan();
        int tipBlockX = ax;
        int tipBlockZ = az;
        int tipY = bottom - 1;
        for (int i = 0; i < length; i++) {
            int y = bottom - 1 - i;
            double t = length == 1 ? 0 : i / (double) length;
            double r = r0 * Math.pow(1 - t, taper);
            if (kind == Spike.HERO) {
                r *= 1 + 0.12 * Math.sin(Math.PI * Math.min(1, t * 3));
            }
            double cx = ax + 0.5 + lx * i + 0.3 * (GroundCover.noise(h, wobbleSeed + i / 5.0, 0.5) - 0.5);
            double cz = az + 0.5 + lz * i + 0.3 * (GroundCover.noise(h, 0.5, wobbleSeed + i / 5.0) - 0.5);
            boolean band = trapped && Math.abs(t - 0.42) < 0.05;
            if (r < 0.62) {
                int bx = (int) Math.floor(cx);
                int bz = (int) Math.floor(cz);
                if (i > 0 && !plan.has(bx, y + 1, bz)) {
                    // A thin tip never jumps sideways: it stays under the layer above.
                    bx = tipBlockX;
                    bz = tipBlockZ;
                }
                plan.add(bx, y, bz, spikePart(kind, crystal, i, length, t, 0, 0, twist, streakSeed));
                tipBlockX = bx;
                tipBlockZ = bz;
                tipY = y;
                continue;
            }
            double cos = Math.cos(axis);
            double sin = Math.sin(axis);
            int reach = (int) Math.ceil(r) + 1;
            int centerX = (int) Math.floor(cx);
            int centerZ = (int) Math.floor(cz);
            for (int bx = centerX - reach; bx <= centerX + reach; bx++) {
                for (int bz = centerZ - reach; bz <= centerZ + reach; bz++) {
                    double px = bx + 0.5 - cx;
                    double pz = bz + 0.5 - cz;
                    double u = (px * cos + pz * sin) / r;
                    double v = (-px * sin + pz * cos) / (r * ratio);
                    double d = u * u + v * v;
                    if (d > 1.0) {
                        continue;
                    }
                    Part part;
                    if (band) {
                        part = bx == centerX && bz == centerZ ? Part.PEARL_LIGHT : Part.LIGHT_BLUE_GLASS;
                    } else {
                        part = spikePart(kind, crystal, i, length, t, Math.sqrt(d), Math.atan2(pz, px), twist, streakSeed);
                    }
                    plan.add(bx, y, bz, part);
                }
            }
            // Keep every layer joined to the one above: its centre, and an L-shaped bridge if the centre moved.
            plan.add(centerX, y, centerZ, plan.has(centerX, y, centerZ) ? plan.part(centerX, y, centerZ)
                    : spikePart(kind, crystal, i, length, t, 0, 0, twist, streakSeed));
            if (i > 0 && !plan.has(centerX, y + 1, centerZ)) {
                Part fill = spikePart(kind, crystal, i, length, t, 0.6, 0, twist, streakSeed);
                if (!plan.has(tipBlockX, y, tipBlockZ)) {
                    plan.add(tipBlockX, y, tipBlockZ, fill);
                }
                if (!plan.has(centerX, y, tipBlockZ)) {
                    plan.add(centerX, y, tipBlockZ, fill);
                }
            }
            tipBlockX = centerX;
            tipBlockZ = centerZ;
            tipY = y;
        }
        if (rod) {
            plan.add(tipBlockX, tipY - 1, tipBlockZ, Part.END_ROD);
        }
        // Root: join the top layer to the belly and give big spikes a collar where they meet it.
        List<int[]> topLayer = new ArrayList<>();
        for (int[] b : plan.blocks) {
            if (b[1] == bottom - 1) {
                topLayer.add(b);
            }
        }
        if (kind == Spike.HERO || kind == Spike.MEDIUM) {
            double collar = r0 + (kind == Spike.HERO ? 1.3 : 0.8);
            int reach = (int) Math.ceil(collar);
            for (int dx = -reach; dx <= reach; dx++) {
                for (int dz = -reach; dz <= reach; dz++) {
                    int bx = ax + dx;
                    int bz = az + dz;
                    if (dx * dx + dz * dz > collar * collar || plan.has(bx, bottom - 1, bz)) {
                        continue;
                    }
                    if (!canvas.inBounds(bx, bottom, bz)) {
                        plan.outside = true;
                        return plan;
                    }
                    // Only where the belly is right above: a collar, not a shelf.
                    if (!canvas.isAir(bx, bottom, bz) && canvas.isAir(bx, bottom - 1, bz)) {
                        plan.add(bx, bottom - 1, bz, Part.SNOW);
                    }
                }
            }
        }
        for (int[] b : topLayer) {
            root(plan, b[0], b[1], b[2], Part.values()[b[3]] == Part.BLUE_ICE ? Part.PACKED_ICE : Part.SNOW);
        }
        return plan;
    }

    private static Part spikePart(Spike kind, boolean crystal, int i, int length, double t, double frac,
                                  double angle, double twist, long streakSeed) {
        if (kind == Spike.FRINGE) {
            return i == 0 ? Part.PACKED_ICE : Part.LIGHT_BLUE_GLASS;
        }
        if (crystal) {
            if (i == 0) {
                return Part.CALCITE;
            }
            return i == length - 1 ? Part.WHITE_GLASS : (i % 2 == 1 ? Part.LIGHT_BLUE_GLASS : Part.CALCITE);
        }
        if (i == length - 1 && length >= 3) {
            return Part.WHITE_GLASS;
        }
        if (t >= kind.glassFrom) {
            return Part.LIGHT_BLUE_GLASS;
        }
        if (t < kind.collar && frac > 0.45) {
            return Part.SNOW;
        }
        if (kind == Spike.HERO || kind == Spike.MEDIUM) {
            // Blue streaks run down the spike, twisting a little.
            double a = angle / (Math.PI * 2) + 0.5 + twist * t * 0.4;
            int bin = Math.floorMod((int) Math.floor(a * 9), 9);
            if (frac > 0.5 && GroundCover.hash(streakSeed, bin, 0) < (kind == Spike.HERO ? 0.32 : 0.22)) {
                return Part.BLUE_ICE;
            }
        }
        return Part.PACKED_ICE;
    }

    // ------------------------------------------------------------------
    // Fungi
    // ------------------------------------------------------------------

    private void fungi(int baseX, int baseZ, Underside u) {
        int i0 = Math.floorDiv(baseX, FUNGUS_GRID) - 1;
        int j0 = Math.floorDiv(baseZ, FUNGUS_GRID) - 1;
        for (int i = i0; i <= i0 + 4; i++) {
            for (int j = j0; j <= j0 + 4; j++) {
                int[] s = site(seed, FUNGUS_SALT, FUNGUS_GRID, FUNGUS_JITTER, i, j);
                if (!inChunk(s, baseX, baseZ) || !u.island(s[0], s[1]) || u.rim(s[0], s[1]) < 2
                        || u.thickness(s[0], s[1]) < 3) {
                    continue;
                }
                FungusSize size = fungusCandidate(i, j);
                if (size == null) {
                    continue;
                }
                long h = (long) (hash(seed, PICK_SALT ^ 0x33L, i, j) * Long.MAX_VALUE);
                if (growFungus(size, species(s[0], s[1], i, j), s[0], s[1], u.bottom(s[0], s[1]), h)) {
                    if (size == FungusSize.BIG) {
                        bigFungi.add(new int[] {s[0], u.bottom(s[0], s[1]), s[1]});
                    }
                    count(switch (size) {
                        case BIG -> Formation.BIG_FUNGUS;
                        case MEDIUM -> Formation.FUNGUS;
                        case SMALL -> Formation.SMALL_FUNGUS;
                    });
                }
            }
        }
    }

    boolean growFungus(FungusSize size, Species species, int x, int z, int bottom, long h) {
        FungusSize[] tries = switch (size) {
            case BIG -> new FungusSize[] {FungusSize.BIG, FungusSize.MEDIUM, FungusSize.SMALL};
            case MEDIUM -> new FungusSize[] {FungusSize.MEDIUM, FungusSize.SMALL};
            case SMALL -> new FungusSize[] {FungusSize.SMALL};
        };
        for (FungusSize each : tries) {
            Plan plan = planFungus(each, species, x, z, bottom, h);
            if (plan != null && commit(plan)) {
                return true;
            }
        }
        return false;
    }

    /** Test/preview hook. */
    boolean plantFungus(String size, Species species, int x, int z, int bottom, long h) {
        return growFungus(FungusSize.valueOf(size), species, x, z, bottom, h);
    }

    /**
     * A hanging lantern fungus: a stem down from the belly, then a cap domed
     * upward like a parasol on a string, its pores (gills) facing down and a
     * frayed skirt around the rim of big ones; some glow from the middle of
     * the gills.
     */
    Plan planFungus(FungusSize size, Species species, int ax, int az, int bottom, long h) {
        Random rnd = new Random(h);
        int stem;
        double rc;
        double[] outer;
        double[] inner;
        switch (size) {
            case BIG -> {
                stem = 5 + rnd.nextInt(4);
                rc = 3.2 + rnd.nextDouble() * 1.2;
                outer = new double[] {0.45, 0.75, 1.0, 1.0};
                inner = new double[] {-1, -1, -1, 0.78};
            }
            case MEDIUM -> {
                stem = 3 + rnd.nextInt(3);
                rc = 2.2 + rnd.nextDouble() * 0.6;
                outer = new double[] {0.55, 1.0};
                inner = new double[] {-1, -1};
            }
            default -> {
                stem = 1 + rnd.nextInt(2);
                rc = 1.0;
                outer = new double[] {rnd.nextDouble() < 0.4 ? 0.3 : 1.05};
                inner = new double[] {-1};
            }
        }
        int layers = outer.length;
        int need = stem + layers + 1;
        int gap = room(ax, bottom - 1, az, need);
        if (gap < need) {
            stem -= need - gap;
        }
        if (stem < 1) {
            return null;
        }
        boolean light = (size == FungusSize.BIG && rnd.nextDouble() < 0.6)
                || (size == FungusSize.MEDIUM && rnd.nextDouble() < 0.25);
        double tiltAngle = rnd.nextDouble() * Math.PI * 2;
        double tilt = size == FungusSize.SMALL ? 0 : 0.2 + rnd.nextDouble() * 0.25;
        int kinkAt = size == FungusSize.BIG ? 2 + rnd.nextInt(Math.max(1, stem - 3)) : Integer.MAX_VALUE;
        int kdx = 0;
        int kdz = 0;
        if (kinkAt != Integer.MAX_VALUE) {
            if (rnd.nextBoolean()) {
                kdx = rnd.nextBoolean() ? 1 : -1;
            } else {
                kdz = rnd.nextBoolean() ? 1 : -1;
            }
        }
        Part cap = species == Species.PALE ? Part.PALE_CAP : Part.BROWN_CAP;
        Part gills = species == Species.PALE ? Part.PALE_GILLS : Part.BROWN_GILLS;

        Plan plan = new Plan();
        int sx = ax;
        int sz = az;
        for (int i = 0; i < stem; i++) {
            int y = bottom - 1 - i;
            if (i == kinkAt) {
                plan.add(sx, y, sz, Part.STEM);
                sx += kdx;
                sz += kdz;
            }
            plan.add(sx, y, sz, Part.STEM);
        }
        if (size == FungusSize.BIG) {
            // A thicker foot where it holds on to the stone.
            int[][] foot = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
            for (int[] f : foot) {
                plan.add(ax + f[0], bottom - 1, az + f[1], Part.STEM);
                if (rnd.nextBoolean()) {
                    plan.add(ax + f[0], bottom - 2, az + f[1], Part.STEM);
                }
            }
        }
        int capTop = bottom - 1 - stem;
        double tx = Math.cos(tiltAngle) * tilt;
        double tz = Math.sin(tiltAngle) * tilt;
        for (int l = 0; l < layers; l++) {
            int y = capTop - l;
            double cx = sx + 0.5 + tx * l;
            double cz = sz + 0.5 + tz * l;
            double ro = outer[l] * rc;
            double ri = inner[l] < 0 ? -1 : inner[l] * rc - 0.95;
            int reach = (int) Math.ceil(ro) + 1;
            for (int bx = sx - reach; bx <= sx + reach; bx++) {
                for (int bz = sz - reach; bz <= sz + reach; bz++) {
                    double d = Math.hypot(bx + 0.5 - cx, bz + 0.5 - cz);
                    if (d > ro + 0.05 || d <= ri) {
                        continue;
                    }
                    if (size == FungusSize.BIG && l == layers - 1
                            && (!plan.has(bx, y + 1, bz) || GroundCover.hash(h, bx * 31 + l, bz) < 0.28)) {
                        continue; // a frayed skirt, always hanging from the cap above
                    }
                    plan.add(bx, y, bz, cap);
                }
            }
        }
        if (light) {
            // Glowing gills: the light sits in the middle of the cap's underside.
            int lowestDisc = size == FungusSize.BIG ? layers - 2 : layers - 1;
            int ly = capTop - lowestDisc;
            plan.add((int) Math.floor(sx + 0.5 + tx * lowestDisc), ly, (int) Math.floor(sz + 0.5 + tz * lowestDisc),
                    Part.PEARL_LIGHT);
        }
        // Gills: every cap block with nothing of the fungus under it shows its pores.
        for (int[] b : plan.blocks) {
            if (b[3] == cap.ordinal() && !plan.has(b[0], b[1] - 1, b[2])) {
                b[3] = gills.ordinal();
            }
        }
        // Root the stem and the foot into the belly.
        List<int[]> roots = new ArrayList<>();
        for (int[] b : plan.blocks) {
            if (b[1] == bottom - 1) {
                roots.add(b);
            }
        }
        for (int[] b : roots) {
            root(plan, b[0], b[1], b[2], Part.STEM);
        }
        return plan;
    }
}
