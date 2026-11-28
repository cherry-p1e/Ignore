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

    @Test
    void deterministicPerChunkRandom() {
        PreviewWorld a = grown(7L, 16);
        PreviewWorld b = grown(7L, 16);
        assertArrayEquals(a.blocks, b.blocks);
        assertArrayEquals(a.faces, b.faces);
    }
}
