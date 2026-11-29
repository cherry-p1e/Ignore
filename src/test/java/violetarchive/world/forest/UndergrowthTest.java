package violetarchive.world.forest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

class UndergrowthTest {
    private static final int GROUND = 60;
    private static final long SEED = 20261128L;
    private static final Set<ForestGrower.Part> ALLOWED = EnumSet.of(ForestGrower.Part.AMETHYST,
            ForestGrower.Part.CALCITE, ForestGrower.Part.SMALL_BUD, ForestGrower.Part.MEDIUM_BUD);

    private static PreviewWorld flat(int n) {
        PreviewWorld world = new PreviewWorld(n / 16, 0);
        for (int x = 0; x < n; x++) {
            for (int z = 0; z < n; z++) {
                world.put(x, GROUND, z, PreviewWorld.END_STONE, 0);
                world.put(x, GROUND - 1, z, PreviewWorld.END_STONE, 0);
            }
        }
        return world;
    }

    /** One tree on flat ground with its drift; returns the grower. */
    private static ForestGrower lone(PreviewWorld world, ForestGrower.Species species, long treeSeed, double density) {
        ForestGrower grower = new ForestGrower(world.canvas(0, 0, 64, 64), treeSeed, density);
        grower.plantOne(species, false, treeSeed, new int[] {32, GROUND, 32});
        grower.growUndergrowth();
        return grower;
    }

    private static PreviewWorld grown(long seed) {
        PreviewWorld world = new PreviewWorld(10, 16);
        world.island(seed);
        world.populate(seed, 16, new Random(seed));
        return world;
    }

    private static double fromTrunk(Undergrowth.Block b) {
        return Math.hypot(b.x() + 0.5 - 33, b.z() + 0.5 - 33);
    }

    /**
     * A drift is densest at the root flare and thins outward; shrubs stand
     * nearer the trunk than lone buds; nothing grows past the drift's reach.
     */
    @Test
    void driftHugsTheTrunkAndThinsOutward() {
        int inner = 0;
        int outer = 0;
        double shrubs = 0;
        int shrubCount = 0;
        double tufts = 0;
        int tuftCount = 0;
        for (long seed = 1; seed <= 12; seed++) {
            PreviewWorld world = flat(64);
            ForestGrower grower = lone(world, ForestGrower.Species.BROAD, seed, 1.0);
            assertFalse(grower.undergrowth().isEmpty(), "a broad tree has a drift, seed " + seed);
            for (Undergrowth.Piece piece : grower.undergrowth()) {
                double d = fromTrunk(piece.blocks().get(0));
                assertTrue(d < 13, "piece " + d + " blocks from the trunk, seed " + seed);
                if (d < 6) {
                    inner++;
                } else {
                    outer++;
                }
                if (piece.size() == Undergrowth.Size.SHRUB) {
                    shrubs += d;
                    shrubCount++;
                } else if (piece.size() == Undergrowth.Size.TUFT) {
                    tufts += d;
                    tuftCount++;
                }
            }
        }
        // Per unit area: the inner disc (r < 6) is about 113 columns, the ring 6..13 about 418.
        assertTrue(inner / 113.0 > 2 * outer / 418.0, "denser near the trunk: " + inner + " vs " + outer);
        assertTrue(shrubCount > 0 && tuftCount > 0, "a mix of sizes");
        assertTrue(shrubs / shrubCount < tufts / tuftCount, "shrubs near the trunk, buds at the edge");
    }

    /** A drift leans one way (toward the light), never an even ring. */
    @Test
    void driftIsLopsided() {
        for (long seed = 1; seed <= 8; seed++) {
            PreviewWorld world = flat(64);
            ForestGrower grower = lone(world, ForestGrower.Species.BROAD, seed, 1.0);
            List<double[]> at = new ArrayList<>();
            for (Undergrowth.Piece piece : grower.undergrowth()) {
                for (Undergrowth.Block b : piece.blocks()) {
                    at.add(new double[] {b.x() + 0.5 - 33, b.z() + 0.5 - 33});
                }
            }
            double best = 0;
            for (int k = 0; k < 16; k++) {
                double a = k * Math.PI / 8;
                int front = 0;
                int back = 0;
                for (double[] p : at) {
                    if (p[0] * Math.cos(a) + p[1] * Math.sin(a) > 0) {
                        front++;
                    } else {
                        back++;
                    }
                }
                best = Math.max(best, front / (double) Math.max(1, back));
            }
            assertTrue(best >= 1.5, "lopsided drift, seed " + seed + ": " + best);
        }
    }

    /**
     * Over a whole forest the undergrowth stays a small share of the
     * ground, every piece belongs to a tree (never confetti over open
     * ground), uses at most three blocks from the End palette, never a
     * shard-bearing crystal, and every crystal grows out of a solid block.
     */
    @Test
    void cappedAnchoredAndSupported() {
        for (long seed : new long[] {SEED, 7L, -6959138535732708688L}) {
            PreviewWorld world = grown(seed);
            assertFalse(world.looseCrystal, "crystal without support");
            assertFalse(world.overwrote, "replaced a block");
            assertFalse(world.outOfRegionWrite, "wrote outside the region");
            List<int[]> spots = new ArrayList<>();
            int n = world.chunks * 16;
            for (int cx = -2; cx <= n / ForestLayout.CELL + 2; cx++) {
                for (int cz = -2; cz <= n / ForestLayout.CELL + 2; cz++) {
                    ForestLayout.Tree tree = ForestLayout.tree(seed, cx, cz);
                    if (tree != null) {
                        spots.add(new int[] {tree.x(), tree.z()});
                    }
                }
            }
            Set<Long> columns = new java.util.HashSet<>();
            for (Undergrowth.Piece piece : world.pieces) {
                Set<ForestGrower.Part> used = EnumSet.noneOf(ForestGrower.Part.class);
                for (Undergrowth.Block b : piece.blocks()) {
                    used.add(b.part());
                    assertTrue(ALLOWED.contains(b.part()), "undergrowth uses " + b.part());
                    columns.add(((long) b.x() << 32) | (b.z() & 0xFFFFFFFFL));
                    assertEquals(PreviewWorld.PART + b.part().ordinal(), world.get(b.x(), b.y(), b.z()), "placed");
                    if (b.part().attached()) {
                        int behind = world.get(b.x() - b.facing().dx, b.y() - b.facing().dy, b.z() - b.facing().dz);
                        assertTrue(PreviewWorld.solid(behind), "bud on solid support");
                        assertEquals(b.facing().ordinal(), world.face(b.x(), b.y(), b.z()), "bud facing");
                    }
                }
                assertTrue(used.size() <= 3, "materials per piece: " + used);
                Undergrowth.Block first = piece.blocks().get(0);
                double near = Double.MAX_VALUE;
                for (int[] s : spots) {
                    near = Math.min(near, Math.hypot(first.x() - s[0], first.z() - s[1]));
                }
                assertTrue(near <= 13, "piece " + near + " blocks from the nearest tree");
            }
            int ground = 0;
            for (int x = 0; x < n; x++) {
                for (int z = 0; z < n; z++) {
                    for (int y = 0; y < PreviewWorld.HEIGHT; y++) {
                        if (world.get(x, y, z) == PreviewWorld.END_STONE) {
                            ground++;
                            break;
                        }
                    }
                }
            }
            double share = columns.size() / (double) ground;
            assertTrue(share > 0.005 && share < 0.06, "undergrowth share of the ground: " + share);
        }
    }

    @Test
    void deterministicAndOffWhenZero() {
        PreviewWorld a = flat(64);
        PreviewWorld b = flat(64);
        List<Undergrowth.Piece> first = lone(a, ForestGrower.Species.SPIRE, 5L, 1.0).undergrowth();
        List<Undergrowth.Piece> second = lone(b, ForestGrower.Species.SPIRE, 5L, 1.0).undergrowth();
        assertEquals(first, second);
        assertTrue(java.util.Arrays.equals(a.blocks, b.blocks));
        assertTrue(lone(flat(64), ForestGrower.Species.BROAD, 5L, 0.0).undergrowth().isEmpty());
        assertTrue(lone(flat(64), ForestGrower.Species.DEAD, 5L, 1.0).undergrowth().isEmpty(), "dead trees stay bare");
    }

    /** Undergrowth never goes over a void edge: every piece stands on ground with solid neighbours. */
    @Test
    void keepsOffVoidEdges() {
        PreviewWorld world = new PreviewWorld(4, 0);
        // A narrow ledge: a 3-wide strip east of the trunk ends at the void.
        for (int x = 0; x < 64; x++) {
            for (int z = 0; z < 64; z++) {
                if (x < 36 || Math.abs(z - 33) <= 1) {
                    world.put(x, GROUND, z, PreviewWorld.END_STONE, 0);
                    world.put(x, GROUND - 1, z, PreviewWorld.END_STONE, 0);
                }
            }
        }
        ForestGrower grower = new ForestGrower(world.canvas(0, 0, 64, 64), 3L, 2.0);
        grower.plantOne(ForestGrower.Species.BROAD, false, 3L, new int[] {32, GROUND, 32});
        grower.growUndergrowth();
        for (Undergrowth.Piece piece : grower.undergrowth()) {
            for (Undergrowth.Block b : piece.blocks()) {
                for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                    int nx = b.x() + d[0];
                    int nz = b.z() + d[1];
                    boolean solid = PreviewWorld.solid(world.get(nx, GROUND, nz))
                            || PreviewWorld.solid(world.get(nx, GROUND - 1, nz));
                    if (b.y() == GROUND + 1 && b.part().solid) {
                        assertTrue(solid, "piece at a void edge: " + b);
                    }
                }
            }
        }
        assertFalse(world.looseCrystal);
    }
}
