package violetarchive.world.forest;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayDeque;
import java.util.EnumSet;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ForestGrowerTest {
    private static final int GROUND = 60;

    private static PreviewWorld grown(long seed, int chunks, int buffer) {
        PreviewWorld world = new PreviewWorld(chunks, 16);
        world.island(seed);
        world.populate(seed, buffer, new Random(seed));
        return world;
    }

    /** A flat end-stone pad of n x n blocks with its top at {@link #GROUND}. */
    private static PreviewWorld flat(int n) {
        PreviewWorld world = new PreviewWorld(n / 16, 0);
        for (int x = 0; x < n; x++) {
            for (int z = 0; z < n; z++) {
                world.put(x, GROUND, z, PreviewWorld.END_STONE, 0);
            }
        }
        return world;
    }

    private static PreviewWorld single(ForestGrower.Species species, boolean hero, long treeSeed) {
        PreviewWorld world = flat(64);
        new ForestGrower(world.canvas(0, 0, 64, 64), treeSeed)
                .plantOne(species, hero, treeSeed, new int[] {32, GROUND, 32});
        return world;
    }

    private static ForestGrower.Part part(int code) {
        return code >= PreviewWorld.PART && code < PreviewWorld.CHORUS
                ? ForestGrower.Part.values()[code - PreviewWorld.PART] : null;
    }

    @Test
    void staysInRegionAndOnlyFillsAir() {
        for (int buffer : new int[] {16, 8, 2}) {
            PreviewWorld world = grown(99L + buffer, 5, buffer);
            assertFalse(world.outOfRegionWrite, "wrote outside the region, buffer " + buffer);
            assertFalse(world.overwrote, "replaced a block, buffer " + buffer);
            assertFalse(world.looseCrystal, "crystal without support, buffer " + buffer);
        }
    }

    @Test
    void growsSeveralSpeciesWithAirBetween() {
        PreviewWorld world = grown(20261128L, 10, 16);
        int kinds = 0;
        for (ForestGrower.Species kind : ForestGrower.Species.values()) {
            kinds += world.grown.getOrDefault(kind, 0) > 0 ? 1 : 0;
        }
        assertTrue(world.grown.getOrDefault(ForestGrower.Species.BROAD, 0) >= 5, "broad trees: " + world.grown);
        assertTrue(kinds >= 3, "species: " + world.grown);
        int trees = world.grown.values().stream().mapToInt(Integer::intValue).sum();
        assertTrue(trees >= 15 && trees <= 100 * 1.5, "trees on 100 chunks: " + trees);
        // Readable stands: crowns cover part of the ground, not all of it.
        int n = world.chunks * 16;
        int covered = 0;
        int ground = 0;
        for (int x = 0; x < n; x++) {
            for (int z = 0; z < n; z++) {
                boolean land = false;
                boolean crown = false;
                for (int y = 0; y < PreviewWorld.HEIGHT; y++) {
                    int code = world.get(x, y, z);
                    land |= code == PreviewWorld.END_STONE;
                    crown |= part(code) == ForestGrower.Part.AMETHYST && y > 66;
                }
                ground += land ? 1 : 0;
                covered += land && crown ? 1 : 0;
            }
        }
        double share = covered / (double) ground;
        assertTrue(share > 0.05 && share < 0.45, "share of ground under crowns: " + share);
    }

    @Test
    void spiresAreTallAndBroadTreesStayInRange() {
        for (long seed = 1; seed <= 8; seed++) {
            assertTrue(height(single(ForestGrower.Species.SPIRE, false, seed)) >= 14, "spire, seed " + seed);
            int hero = height(single(ForestGrower.Species.SPIRE, true, seed));
            assertTrue(hero >= 22 && hero <= 28, "hero spire " + hero + ", seed " + seed);
            int broad = height(single(ForestGrower.Species.BROAD, false, seed));
            assertTrue(broad >= 14 && broad <= 21, "broad " + broad + ", seed " + seed);
            int big = height(single(ForestGrower.Species.BROAD, true, seed));
            assertTrue(big >= 18 && big <= 23, "hero broad " + big + ", seed " + seed);
        }
    }

    private static int height(PreviewWorld world) {
        int top = GROUND;
        for (int x = 0; x < 64; x++) {
            for (int z = 0; z < 64; z++) {
                for (int y = GROUND + 1; y < PreviewWorld.HEIGHT; y++) {
                    ForestGrower.Part p = part(world.get(x, y, z));
                    if (p != null && p.solid) {
                        top = Math.max(top, y);
                    }
                }
            }
        }
        return top - GROUND;
    }

    @Test
    void treesShrinkOrSkipAtTheRegionEdge() {
        PreviewWorld world = flat(16);
        ForestGrower grower = new ForestGrower(world.canvas(0, 0, 16, 16), 3L);
        grower.plantOne(ForestGrower.Species.BROAD, false, 3L, new int[] {1, GROUND, 1});
        grower.plantOne(ForestGrower.Species.SPIRE, true, 4L, new int[] {14, GROUND, 14});
        assertFalse(world.outOfRegionWrite);
    }

    /**
     * Materials by rule: a tree uses one structure block, one crystal mass
     * (budding amethyst counts as amethyst) and accents on at most about
     * 6 % of its blocks, crystals at its foot included.
     */
    @Test
    void atMostThreeMaterialsPerTree() {
        Set<ForestGrower.Part> structure = EnumSet.of(ForestGrower.Part.DEEPSLATE, ForestGrower.Part.BLACKSTONE,
                ForestGrower.Part.CALCITE);
        for (ForestGrower.Species species : ForestGrower.Species.values()) {
            for (long seed = 1; seed <= 6; seed++) {
                PreviewWorld world = single(species, seed % 3 == 0, seed);
                Set<ForestGrower.Part> used = EnumSet.noneOf(ForestGrower.Part.class);
                int total = 0;
                int accents = 0;
                for (int x = 0; x < 64; x++) {
                    for (int z = 0; z < 64; z++) {
                        for (int y = GROUND + 1; y < PreviewWorld.HEIGHT; y++) {
                            ForestGrower.Part p = part(world.get(x, y, z));
                            if (p == null) {
                                continue;
                            }
                            total++;
                            used.add(p);
                            accents += p.attached() || p == ForestGrower.Part.PEARL_LIGHT ? 1 : 0;
                        }
                    }
                }
                long dark = used.stream().filter(structure::contains).count();
                long mass = used.stream().filter(p -> p == ForestGrower.Part.AMETHYST).count();
                assertTrue(dark <= 1, species + " seed " + seed + " structure blocks " + used);
                assertTrue(mass <= 1, species + " seed " + seed + " mass blocks " + used);
                assertTrue(accents <= Math.max(3, total * 0.06), species + " seed " + seed + " accents "
                        + accents + " of " + total);
            }
        }
    }

    /**
     * Broad trees read as trees: the trunk shows under the crown, the crown
     * is wider than tall, limbs leave the trunk at several heights, wood is
     * one 6-connected piece, and nothing floats.
     */
    @Test
    void broadTreesReadAsUmbrellas() {
        for (long seed = 1; seed <= 8; seed++) {
            PreviewWorld world = single(ForestGrower.Species.BROAD, seed == 4, seed);
            int crownLow = Integer.MAX_VALUE;
            int crownHigh = 0;
            int minX = 64;
            int maxX = 0;
            int minZ = 64;
            int maxZ = 0;
            Set<Integer> limbHeights = new java.util.HashSet<>();
            for (int x = 0; x < 64; x++) {
                for (int z = 0; z < 64; z++) {
                    for (int y = GROUND + 1; y < PreviewWorld.HEIGHT; y++) {
                        ForestGrower.Part p = part(world.get(x, y, z));
                        if (p == ForestGrower.Part.AMETHYST || p == ForestGrower.Part.BUDDING) {
                            crownLow = Math.min(crownLow, y);
                            crownHigh = Math.max(crownHigh, y);
                            minX = Math.min(minX, x);
                            maxX = Math.max(maxX, x);
                            minZ = Math.min(minZ, z);
                            maxZ = Math.max(maxZ, z);
                        }
                        boolean off = Math.abs(x - 33) > 3 || Math.abs(z - 33) > 3;
                        if (p == ForestGrower.Part.DEEPSLATE && off && y > GROUND + 3) {
                            limbHeights.add(y);
                        }
                    }
                }
            }
            int height = height(world);
            assertTrue(crownLow - GROUND >= height * 0.4, "trunk shows, seed " + seed + ": crown from "
                    + (crownLow - GROUND) + " of " + height);
            int width = Math.max(maxX - minX, maxZ - minZ) + 1;
            assertTrue(width >= 1.3 * (crownHigh - crownLow + 1), "crown wider than tall, seed " + seed);
            assertTrue(limbHeights.size() >= 4, "limbs at several heights, seed " + seed + ": " + limbHeights);
            assertEquals(1, woodPieces(world), "one wooden piece, seed " + seed);
            assertTrue(connected(world, 64), "no floating blocks, seed " + seed);
        }
    }

    /** Pieces of wood above the ground, counted 6-connected (limbs never hang on edges or corners). */
    private static int woodPieces(PreviewWorld world) {
        boolean[] seen = new boolean[64 * 64 * PreviewWorld.HEIGHT];
        int pieces = 0;
        for (int x = 0; x < 64; x++) {
            for (int z = 0; z < 64; z++) {
                for (int y = GROUND + 1; y < PreviewWorld.HEIGHT; y++) {
                    int start = (x * 64 + z) * PreviewWorld.HEIGHT + y;
                    if (part(world.get(x, y, z)) != ForestGrower.Part.DEEPSLATE || seen[start]) {
                        continue;
                    }
                    pieces++;
                    ArrayDeque<int[]> queue = new ArrayDeque<>();
                    queue.add(new int[] {x, y, z});
                    seen[start] = true;
                    while (!queue.isEmpty()) {
                        int[] at = queue.poll();
                        for (ForestGrower.Face f : ForestGrower.Face.values()) {
                            int nx = at[0] + f.dx;
                            int ny = at[1] + f.dy;
                            int nz = at[2] + f.dz;
                            if (nx < 0 || nz < 0 || nx >= 64 || nz >= 64 || ny <= GROUND) {
                                continue;
                            }
                            int i = (nx * 64 + nz) * PreviewWorld.HEIGHT + ny;
                            if (!seen[i] && part(world.get(nx, ny, nz)) == ForestGrower.Part.DEEPSLATE) {
                                seen[i] = true;
                                queue.add(new int[] {nx, ny, nz});
                            }
                        }
                    }
                }
            }
        }
        return pieces;
    }

    /** True if every solid block above the ground touches (26-way) the ground through solid blocks. */
    private static boolean connected(PreviewWorld world, int n) {
        boolean[] seen = new boolean[n * n * PreviewWorld.HEIGHT];
        ArrayDeque<int[]> queue = new ArrayDeque<>();
        for (int x = 0; x < n; x++) {
            for (int z = 0; z < n; z++) {
                seen[(x * n + z) * PreviewWorld.HEIGHT + GROUND] = true;
                queue.add(new int[] {x, GROUND, z});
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
                        if (x < 0 || z < 0 || x >= n || z >= n || y <= GROUND || y >= PreviewWorld.HEIGHT) {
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
                for (int y = GROUND + 1; y < PreviewWorld.HEIGHT; y++) {
                    if (PreviewWorld.solid(world.get(x, y, z)) && !seen[(x * n + z) * PreviewWorld.HEIGHT + y]) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    /**
     * Chorus plants rooted in forest chunks are removed whole; one rooted in
     * a chunk that is not forest stays whole, even where it reaches into the
     * forest; nothing is left floating.
     */
    @Test
    void clearsForestChorusWhole() {
        PreviewWorld world = flat(64);
        world.notForest.add(0L); // chunk (0, 0) is not forest
        assertTrue(world.chorus(12, 5, 4)); // rooted outside, branch reaches into chunk (1, 0)
        assertTrue(world.chorus(30, 30, 5));
        assertTrue(world.chorus(40, 40, 3));
        ForestGrower grower = new ForestGrower(world.canvas(16, 0, 64, 64), 1L);
        grower.clearChorus(2, 1, 0, PreviewWorld.HEIGHT);
        int left = 0;
        for (int x = 0; x < 64; x++) {
            for (int z = 0; z < 64; z++) {
                for (int y = 0; y < PreviewWorld.HEIGHT; y++) {
                    left += world.get(x, y, z) == PreviewWorld.CHORUS ? 1 : 0;
                }
            }
        }
        assertEquals(4 + 3 + 2, left, "only the plant rooted outside the forest is left");
        assertEquals(world.get(15, GROUND + 4, 5), PreviewWorld.CHORUS, "its branch is whole");
        assertFalse(world.overwrote);
    }

    @Test
    void deterministicAndOrderIndependent() {
        PreviewWorld a = grown(7L, 5, 16);
        PreviewWorld b = grown(7L, 5, 16);
        assertArrayEquals(a.blocks, b.blocks);
        assertArrayEquals(a.faces, b.faces);
        PreviewWorld c = new PreviewWorld(5, 16);
        c.island(7L);
        c.populate(7L, 16, new Random(12345));
        int differ = 0;
        int trees = 0;
        for (int i = 0; i < a.blocks.length; i++) {
            differ += a.blocks[i] != c.blocks[i] ? 1 : 0;
            trees += a.blocks[i] >= PreviewWorld.PART ? 1 : 0;
        }
        assertTrue(differ <= trees * 0.02, "chunk order changed " + differ + " of " + trees + " blocks");
    }
}
