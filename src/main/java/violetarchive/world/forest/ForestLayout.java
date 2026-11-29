package violetarchive.world.forest;

/**
 * Where trees stand, decided per world position and never per chunk, so
 * every chunk agrees with its neighbours whatever order they generate in.
 * The ground is cut into {@value #CELL}-block cells; each cell holds at most
 * one candidate tree at a jittered spot, with its species and a priority from
 * {@code hash(seed, cell)}. A candidate is dropped where a 56-block density
 * noise makes a clearing, and it is rejected if a higher-priority candidate
 * in a nearby cell stands closer than the sum of both crown radii minus one,
 * so crowns keep apart instead of merging. A 44-block grove noise sets
 * spire groves (spires and the odd dead tree) apart from canopy groves
 * (broad, young and dead trees, fallen logs); heroes are the biggest of
 * each kind and win every spacing contest.
 */
public final class ForestLayout {
    /** Cell edge in blocks; at most one tree per cell. */
    public static final int CELL = 10;
    private static final long X_SALT = 0x6A09E667F3BCC909L;
    private static final long Z_SALT = 0x3C6EF372FE94F82BL;
    private static final long KEEP_SALT = 0xA54FF53A5F1D36F1L;
    private static final long KIND_SALT = 0x510E527FADE682D1L;
    private static final long PRIORITY_SALT = 0x9B05688C2B3E6C1FL;
    private static final long TREE_SALT = 0x428A2F98D728AE22L;
    private static final long DENSITY_SALT = 0x7137449123EF65CDL;
    private static final long GROVE_SALT = 0xB5C0FBCFEC4D3B2FL;

    /** One tree: its spot (block x, z), kind, hero flag, spacing priority and shape seed. */
    public record Tree(int x, int z, ForestGrower.Species species, boolean hero, double priority, long seed) {
        /** Crown radius used for spacing. */
        public int radius() {
            return species.radius(hero);
        }
    }

    private ForestLayout() {
    }

    /** The candidate of a cell, before spacing, or null for an empty cell. */
    static Tree candidate(long seed, int cellX, int cellZ) {
        int x = cellX * CELL + (int) (GroundCover.hash(seed ^ X_SALT, cellX, cellZ) * CELL);
        int z = cellZ * CELL + (int) (GroundCover.hash(seed ^ Z_SALT, cellX, cellZ) * CELL);
        double presence = presence(seed, x, z);
        if (GroundCover.hash(seed ^ KEEP_SALT, cellX, cellZ) >= 0.1 + 0.9 * presence) {
            return null;
        }
        double grove = GroundCover.noise(seed ^ GROVE_SALT, x / 44.0, z / 44.0);
        double roll = GroundCover.hash(seed ^ KIND_SALT, cellX, cellZ);
        ForestGrower.Species species;
        boolean hero = false;
        if (spireGrove(grove)) {
            hero = roll < 0.12;
            species = roll < 0.9 ? ForestGrower.Species.SPIRE : ForestGrower.Species.DEAD;
        } else {
            hero = roll < 0.08;
            species = roll < 0.62 ? ForestGrower.Species.BROAD
                    : roll < 0.84 ? ForestGrower.Species.YOUNG
                    : roll < 0.93 ? ForestGrower.Species.DEAD
                    : ForestGrower.Species.FALLEN;
        }
        double priority = GroundCover.hash(seed ^ PRIORITY_SALT, cellX, cellZ)
                + (hero ? 1.0 : species.big ? 0.5 : 0.0);
        long treeSeed = seed ^ (cellX * 0x9E3779B97F4A7C15L) ^ (cellZ * 0xC2B2AE3D27D4EB4FL) ^ TREE_SALT;
        return new Tree(x, z, species, hero, priority, treeSeed);
    }

    /**
     * How wooded the ground at a block is, 0 in a clearing to 1 deep in a
     * stand: the share of cells there that keep a tree is {@code 0.1 + 0.9 * presence}.
     */
    static double presence(long seed, int x, int z) {
        double density = GroundCover.noise(seed ^ DENSITY_SALT, x / 56.0, z / 56.0);
        return Math.clamp((density - 0.2) / 0.3, 0.0, 1.0);
    }

    static boolean spireGrove(double grove) {
        return grove > 0.62;
    }

    /** The cell's tree after spacing, or null. */
    public static Tree tree(long seed, int cellX, int cellZ) {
        Tree tree = candidate(seed, cellX, cellZ);
        if (tree == null) {
            return null;
        }
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                if (dx == 0 && dz == 0) {
                    continue;
                }
                Tree other = candidate(seed, cellX + dx, cellZ + dz);
                if (other == null || other.priority() <= tree.priority()) {
                    continue;
                }
                int need = tree.radius() + other.radius() - 1;
                long ddx = other.x() - tree.x();
                long ddz = other.z() - tree.z();
                if (ddx * ddx + ddz * ddz < (long) need * need) {
                    return null;
                }
            }
        }
        return tree;
    }
}
