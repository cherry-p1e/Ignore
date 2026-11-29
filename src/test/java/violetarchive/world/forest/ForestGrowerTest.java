package violetarchive.world.forest;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;
import org.junit.jupiter.api.Test;

class ForestGrowerTest {
    private static PreviewWorld grown(long seed, int buffer) {
        PreviewWorld world = new PreviewWorld(5, 16);
        world.island(seed);
        world.populate(seed, buffer, new Random(seed));
        return world;
    }

    @Test
    void staysInRegionAndOnlyFillsAir() {
        for (int buffer : new int[] {16, 8, 2}) {
            PreviewWorld world = grown(99L + buffer, buffer);
            assertFalse(world.outOfRegionWrite, "wrote outside the region, buffer " + buffer);
            assertFalse(world.overwrote, "replaced a block, buffer " + buffer);
            assertFalse(world.looseCrystal, "crystal without support, buffer " + buffer);
        }
    }

    @Test
    void growsAMixOfSpecies() {
        PreviewWorld world = grown(20261128L, 16);
        for (ForestGrower.Species kind : new ForestGrower.Species[] {
                ForestGrower.Species.SPIRE, ForestGrower.Species.BROAD, ForestGrower.Species.SAPLING}) {
            assertTrue(world.grown.getOrDefault(kind, 0) >= 3, kind + " in " + world.grown);
        }
        int trees = world.grown.values().stream().mapToInt(Integer::intValue).sum();
        assertTrue(trees >= 25 * 3 && trees <= 25 * 10, "trees per 25 chunks: " + trees);
    }

    @Test
    void spiresAreTall() {
        PreviewWorld world = new PreviewWorld(3, 0);
        for (int x = 0; x < 48; x++) {
            for (int z = 0; z < 48; z++) {
                world.put(x, 60, z, PreviewWorld.END_STONE, 0);
            }
        }
        ForestGrower grower = new ForestGrower(world.canvas(0, 0, 48, 48), new Random(5), 5L);
        grower.plantOne(ForestGrower.Species.SPIRE, new int[] {24, 60, 24});
        int top = 60;
        for (int y = 61; y < PreviewWorld.HEIGHT; y++) {
            for (int x = 18; x <= 30; x++) {
                for (int z = 18; z <= 30; z++) {
                    if (world.get(x, y, z) != PreviewWorld.AIR) {
                        top = y;
                    }
                }
            }
        }
        assertTrue(top - 60 >= 14, "spire height " + (top - 60));
    }

    @Test
    void treesShrinkOrSkipAtTheRegionEdge() {
        PreviewWorld world = new PreviewWorld(1, 0);
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                world.put(x, 60, z, PreviewWorld.END_STONE, 0);
            }
        }
        ForestGrower grower = new ForestGrower(world.canvas(0, 0, 16, 16), new Random(3), 3L);
        grower.plantOne(ForestGrower.Species.BROAD, new int[] {1, 60, 1});
        grower.plantOne(ForestGrower.Species.SPIRE, new int[] {14, 60, 14});
        assertFalse(world.outOfRegionWrite);
    }

    /**
     * Broad trees are not lollipops: limbs leave the trunk at several
     * heights, crowns are darker underneath than on top, the ground under
     * the crown is shaded darker, and no block of the tree floats.
     */
    @Test
    void broadTreesHaveStaggeredLimbsDarkUndersidesAndShade() {
        for (long seed = 1; seed <= 6; seed++) {
            PreviewWorld world = new PreviewWorld(4, 0);
            for (int x = 0; x < 64; x++) {
                for (int z = 0; z < 64; z++) {
                    world.put(x, 60, z, PreviewWorld.END_STONE, 0);
                }
            }
            ForestGrower grower = new ForestGrower(world.canvas(0, 0, 64, 64), new Random(seed), seed);
            grower.plantOne(ForestGrower.Species.BROAD, new int[] {32, 60, 32});
            java.util.Set<Integer> limbHeights = new java.util.HashSet<>();
            int darkBottom = 0;
            int darkTop = 0;
            int shaded = 0;
            for (int x = 0; x < 64; x++) {
                for (int z = 0; z < 64; z++) {
                    int ground = world.get(x, 60, z);
                    if (ground == part(ForestGrower.Part.TUFF) || ground == part(ForestGrower.Part.SMOOTH_BASALT)) {
                        shaded++;
                    }
                    ForestGrower.Part lowest = null;
                    ForestGrower.Part highest = null;
                    for (int y = 61; y < PreviewWorld.HEIGHT; y++) {
                        int code = world.get(x, y, z);
                        if (code < PreviewWorld.PART) {
                            continue;
                        }
                        ForestGrower.Part p = ForestGrower.Part.values()[code - PreviewWorld.PART];
                        boolean awayFromTrunk = Math.abs(x - 32.5) > 3 || Math.abs(z - 32.5) > 3;
                        if (awayFromTrunk && y > 64 && (p == ForestGrower.Part.DEEPSLATE || p == ForestGrower.Part.TUFF
                                || p == ForestGrower.Part.BLACKSTONE)) {
                            limbHeights.add(y);
                        }
                        if (crystal(p)) {
                            lowest = lowest == null ? p : lowest;
                            highest = p;
                        }
                    }
                    darkBottom += dark(lowest) ? 1 : 0;
                    darkTop += dark(highest) ? 1 : 0;
                }
            }
            assertTrue(limbHeights.size() >= 5, "limbs at several heights, seed " + seed + ": " + limbHeights);
            assertTrue(darkBottom > 2 * darkTop + 5,
                    "darker underside, seed " + seed + ": dark bottoms " + darkBottom + ", dark tops " + darkTop);
            assertTrue(shaded >= 10, "shade under the crown, seed " + seed + ": " + shaded);
            assertTrue(connected(world, 64), "no floating blocks, seed " + seed);
        }
    }

    private static boolean crystal(ForestGrower.Part p) {
        return p.solid && !p.dark() && p != ForestGrower.Part.CALCITE && p != ForestGrower.Part.DEEPSLATE;
    }

    private static boolean dark(ForestGrower.Part p) {
        return p == ForestGrower.Part.TINTED_GLASS || p == ForestGrower.Part.PURPLE_GLASS
                || p == ForestGrower.Part.CRYING_OBSIDIAN;
    }

    private static int part(ForestGrower.Part p) {
        return PreviewWorld.PART + p.ordinal();
    }

    /** True if every solid block above the ground touches (26-way) the ground through solid blocks. */
    private static boolean connected(PreviewWorld world, int n) {
        boolean[] seen = new boolean[n * n * PreviewWorld.HEIGHT];
        java.util.ArrayDeque<int[]> queue = new java.util.ArrayDeque<>();
        for (int x = 0; x < n; x++) {
            for (int z = 0; z < n; z++) {
                seen[(x * n + z) * PreviewWorld.HEIGHT + 60] = true;
                queue.add(new int[] {x, 60, z});
            }
        }
        while (!queue.isEmpty()) {
            int[] at = queue.poll();
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        int x = at[0] + dx;
                        int y = at[1] + dy;
                        int z = at[2] + dz;
                        if (x < 0 || z < 0 || x >= n || z >= n || y < 61 || y >= PreviewWorld.HEIGHT) {
                            continue;
                        }
                        int i = (x * n + z) * PreviewWorld.HEIGHT + y;
                        if (!seen[i] && PreviewWorld.solid(world.get(x, y, z))) {
                            seen[i] = true;
                            queue.add(new int[] {x, y, z});
                        }
                    }
                }
            }
        }
        for (int x = 0; x < n; x++) {
            for (int z = 0; z < n; z++) {
                for (int y = 61; y < PreviewWorld.HEIGHT; y++) {
                    if (PreviewWorld.solid(world.get(x, y, z)) && !seen[(x * n + z) * PreviewWorld.HEIGHT + y]) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    @Test
    void deterministicPerChunkRandom() {
        PreviewWorld a = grown(7L, 16);
        PreviewWorld b = grown(7L, 16);
        assertArrayEquals(a.blocks, b.blocks);
        assertArrayEquals(a.faces, b.faces);
    }
}
