package violetarchive.world.frost;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayDeque;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Test;

class FrostGrowerTest {
    private static final long SEED = -6959138535732708688L;
    private static final FrostNoise NOISE = new FrostNoise(SEED, FrostTuning.DEFAULT.coverage());
    private static final int[] AREA = FrostWorld.frozenArea(NOISE, 5, 3000, 0);

    private static FrostWorld grown(FrostTuning tuning, int buffer, long order) {
        FrostWorld world = new FrostWorld(5, 16, AREA[0], AREA[1]);
        world.island(SEED, 0.9);
        world.populate(NOISE, tuning, buffer, new Random(order));
        return world;
    }

    @Test
    void staysInRegionAndReplacesOnlyAirOrEndStone() {
        for (int buffer : new int[] {16, 8, 2}) {
            FrostWorld world = grown(FrostTuning.DEFAULT, buffer, buffer);
            assertFalse(world.outOfRegionWrite, "wrote outside the region, buffer " + buffer);
            assertFalse(world.overwrote, "replaced something it should not, buffer " + buffer);
            assertFalse(world.wroteTop, "touched the island top, buffer " + buffer);
        }
    }

    @Test
    void growsEveryFormation() {
        FrostWorld world = grown(FrostTuning.DEFAULT, 16, 1);
        Map<FrostGrower.Formation, Integer> g = world.grown;
        assertTrue(g.getOrDefault(FrostGrower.Formation.CRUST, 0) > 2000, "crust " + g);
        assertTrue(g.getOrDefault(FrostGrower.Formation.HERO, 0) >= 1, "hero " + g);
        assertTrue(g.getOrDefault(FrostGrower.Formation.MEDIUM, 0) >= 3, "medium " + g);
        assertTrue(g.getOrDefault(FrostGrower.Formation.SMALL, 0)
                + g.getOrDefault(FrostGrower.Formation.CRYSTAL, 0) >= 5, "small " + g);
        assertTrue(g.getOrDefault(FrostGrower.Formation.FRINGE, 0) >= 5, "fringe " + g);
        int fungi = g.getOrDefault(FrostGrower.Formation.BIG_FUNGUS, 0) + g.getOrDefault(FrostGrower.Formation.FUNGUS, 0)
                + g.getOrDefault(FrostGrower.Formation.SMALL_FUNGUS, 0);
        assertTrue(fungi >= 3, "fungi " + g);
        // A cluster, not a carpet: hero spikes stay a minority of all spikes.
        int spikes = g.getOrDefault(FrostGrower.Formation.HERO, 0) + g.getOrDefault(FrostGrower.Formation.MEDIUM, 0)
                + g.getOrDefault(FrostGrower.Formation.SMALL, 0) + g.getOrDefault(FrostGrower.Formation.CRYSTAL, 0);
        assertTrue(g.get(FrostGrower.Formation.HERO) * 4 <= spikes, "heroes " + g);
    }

    @Test
    void paletteKeepsItsRoles() {
        FrostWorld world = grown(FrostTuning.DEFAULT, 16, 2);
        int[] count = new int[FrostGrower.Part.values().length];
        for (byte code : world.blocks) {
            if (code >= FrostWorld.PART) {
                count[code - FrostWorld.PART]++;
            }
        }
        int snow = count[FrostGrower.Part.SNOW.ordinal()];
        int packed = count[FrostGrower.Part.PACKED_ICE.ordinal()];
        int blue = count[FrostGrower.Part.BLUE_ICE.ordinal()];
        assertTrue(snow > packed / 2, "snow leads the crust: snow " + snow + " packed " + packed);
        assertTrue(blue > 0 && blue < packed, "blue ice is the accent: blue " + blue + " packed " + packed);
        assertTrue(count[FrostGrower.Part.LIGHT_BLUE_GLASS.ordinal()] > 0, "glass tips");
        assertTrue(count[FrostGrower.Part.BROWN_CAP.ordinal()] + count[FrostGrower.Part.PALE_CAP.ordinal()]
                + count[FrostGrower.Part.BROWN_GILLS.ordinal()] + count[FrostGrower.Part.PALE_GILLS.ordinal()] > 0,
                "fungus caps");
        int lights = count[FrostGrower.Part.END_ROD.ordinal()] + count[FrostGrower.Part.PEARL_LIGHT.ordinal()];
        int total = 0;
        for (int c : count) {
            total += c;
        }
        assertTrue(lights > 0 && lights * 100 < total, "lights are rare: " + lights + " of " + total);
    }

    @Test
    void nothingFloats() {
        FrostWorld world = grown(FrostTuning.DEFAULT, 16, 3);
        int x0 = world.ox - world.pad;
        int z0 = world.oz - world.pad;
        int size = world.size;
        boolean[] seen = new boolean[size * size * FrostWorld.HEIGHT];
        ArrayDeque<int[]> queue = new ArrayDeque<>();
        for (int x = x0; x < x0 + size; x++) {
            for (int z = z0; z < z0 + size; z++) {
                for (int y = 0; y < FrostWorld.HEIGHT; y++) {
                    if (world.get(x, y, z) == FrostWorld.END_STONE) {
                        mark(seen, queue, world, x, y, z);
                    }
                }
            }
        }
        int[][] steps = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
        while (!queue.isEmpty()) {
            int[] at = queue.poll();
            for (int[] s : steps) {
                int x = at[0] + s[0];
                int y = at[1] + s[1];
                int z = at[2] + s[2];
                if (world.contains(x, y, z) && world.get(x, y, z) != FrostWorld.AIR) {
                    mark(seen, queue, world, x, y, z);
                }
            }
        }
        int loose = 0;
        String example = "";
        for (int x = x0; x < x0 + size; x++) {
            for (int z = z0; z < z0 + size; z++) {
                for (int y = 0; y < FrostWorld.HEIGHT; y++) {
                    if (world.get(x, y, z) != FrostWorld.AIR && !seen[index(world, x, y, z)]) {
                        loose++;
                        example = x + " " + y + " " + z + " " + FrostWorld.part(world.get(x, y, z));
                    }
                }
            }
        }
        assertEquals(0, loose, "floating blocks, e.g. " + example);
    }

    private static int index(FrostWorld w, int x, int y, int z) {
        return ((x - w.ox + w.pad) * w.size + (z - w.oz + w.pad)) * FrostWorld.HEIGHT + y;
    }

    private static void mark(boolean[] seen, ArrayDeque<int[]> queue, FrostWorld w, int x, int y, int z) {
        int i = index(w, x, y, z);
        if (!seen[i]) {
            seen[i] = true;
            queue.add(new int[] {x, y, z});
        }
    }

    @Test
    void endRodsHangAndHeroesTaper() {
        FrostWorld world = new FrostWorld(3, 0, AREA[0], AREA[1]);
        int cx = world.ox + 24;
        int cz = world.oz + 24;
        for (int x = world.ox; x < world.ox + 48; x++) {
            for (int z = world.oz; z < world.oz + 48; z++) {
                for (int y = 90; y <= 100; y++) {
                    world.put(x, y, z, FrostWorld.END_STONE);
                }
            }
        }
        FrostGrower grower = new FrostGrower(world.canvas(world.ox, world.oz, world.ox + 48, world.oz + 48),
                NOISE, FrostTuning.DEFAULT, 0);
        int rods = 0;
        for (long h = 1; h <= 12; h++) {
            FrostWorld fresh = copyOf(world);
            FrostGrower g = new FrostGrower(fresh.canvas(fresh.ox, fresh.oz, fresh.ox + 48, fresh.oz + 48),
                    NOISE, FrostTuning.DEFAULT, 0);
            assertTrue(g.plantSpike("HERO", cx, cz, 90, h * 7919L), "hero " + h);
            int root = width(fresh, cx, 89, cz);
            int lowest = 89;
            for (int y = 89; y >= 0; y--) {
                if (width(fresh, cx, y, cz) > 0) {
                    lowest = y;
                }
            }
            int length = 90 - lowest;
            assertTrue(length >= 10, "hero length " + length);
            assertTrue(root >= 5, "hero root width " + root);
            assertTrue(width(fresh, cx, lowest + 2, cz) < root, "tapers");
            for (int x = cx - 12; x <= cx + 12; x++) {
                for (int z = cz - 12; z <= cz + 12; z++) {
                    for (int y = 0; y < 90; y++) {
                        if (FrostWorld.part(fresh.get(x, y, z)) == FrostGrower.Part.END_ROD) {
                            rods++;
                            assertNotNull(FrostWorld.part(fresh.get(x, y + 1, z)), "rod hangs from ice");
                        }
                    }
                }
            }
        }
        assertTrue(rods >= 4, "most heroes have a light at the tip: " + rods);
        assertNotNull(grower);
    }

    /** Widest extent along x of the formation at height y around (cx, cz). */
    private static int width(FrostWorld w, int cx, int y, int cz) {
        int min = Integer.MAX_VALUE;
        int max = Integer.MIN_VALUE;
        for (int x = cx - 14; x <= cx + 14; x++) {
            for (int z = cz - 14; z <= cz + 14; z++) {
                if (w.get(x, y, z) != FrostWorld.AIR) {
                    min = Math.min(min, x);
                    max = Math.max(max, x);
                }
            }
        }
        return max < min ? 0 : max - min + 1;
    }

    private static FrostWorld copyOf(FrostWorld w) {
        FrostWorld c = new FrostWorld(w.chunks, w.pad, w.chunkX0, w.chunkZ0);
        System.arraycopy(w.blocks, 0, c.blocks, 0, w.blocks.length);
        return c;
    }

    @Test
    void optionsTurnFormationsOff() {
        FrostWorld bare = grown(new FrostTuning(true, 0.22, 1.0, 0.0, false, 1.0), 16, 4);
        for (byte code : bare.blocks) {
            FrostGrower.Part part = FrostWorld.part(code);
            assertTrue(part == null || part == FrostGrower.Part.SNOW || part == FrostGrower.Part.PACKED_ICE
                    || part == FrostGrower.Part.BLUE_ICE || part == FrostGrower.Part.CALCITE, "only crust: " + part);
        }
        assertFalse(bare.grown.containsKey(FrostGrower.Formation.HERO));
    }

    @Test
    void deterministic() {
        FrostWorld a = grown(FrostTuning.DEFAULT, 16, 9);
        FrostWorld b = grown(FrostTuning.DEFAULT, 16, 9);
        assertArrayEquals(a.blocks, b.blocks);
    }

    @Test
    void biomeBandStaysUnderTheTop() {
        FrostWorld world = new FrostWorld(5, 16, AREA[0], AREA[1]);
        world.island(SEED, 0.9);
        Underside u = Underside.scan((x, y, z) -> world.get(x, y, z) != FrostWorld.AIR,
                world.ox - 16, world.oz - 16, 80 + 32, 0, FrostWorld.HEIGHT, FrostWorld.HEIGHT);
        int bands = 0;
        for (int x0 = world.ox; x0 < world.ox + 80; x0 += 4) {
            for (int z0 = world.oz; z0 < world.oz + 80; z0 += 4) {
                int[] band = FrostPopulator.band(NOISE, u, x0, z0, 0, FrostWorld.HEIGHT, 1.0);
                if (band == null) {
                    continue;
                }
                bands++;
                assertEquals(0, band[0] % 4, "cell aligned");
                for (int x = x0; x < x0 + 4; x++) {
                    for (int z = z0; z < z0 + 4; z++) {
                        if (u.island(x, z)) {
                            assertTrue(band[1] <= u.top(x, z) - FrostPopulator.TOP_CLEARANCE,
                                    "band reaches " + band[1] + " under a top at " + u.top(x, z));
                        }
                    }
                }
            }
        }
        assertTrue(bands > 100, "painted cells " + bands);
    }
}
