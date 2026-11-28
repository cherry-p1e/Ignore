package violetarchive.world.forest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class BiomeCellsTest {
    @Test
    void oneCornerPerFourCubedCell() {
        List<int[]> cells = BiomeCells.chunkCells(-3, 5, 0, 256);
        assertEquals(4 * 4 * 64, cells.size());
        Set<String> unique = new HashSet<>();
        for (int[] c : cells) {
            assertEquals(0, Math.floorMod(c[0], 4));
            assertEquals(0, Math.floorMod(c[1], 4));
            assertEquals(0, Math.floorMod(c[2], 4));
            assertTrue(c[0] >= -48 && c[0] < -32, "x " + c[0]);
            assertTrue(c[2] >= 80 && c[2] < 96, "z " + c[2]);
            unique.add(c[0] + "," + c[1] + "," + c[2]);
        }
        assertEquals(cells.size(), unique.size());
    }

    @Test
    void everyBlockOfTheChunkFallsInAListedCell() {
        List<int[]> cells = BiomeCells.chunkCells(2, -1, -64, 320);
        Set<String> corners = new HashSet<>();
        for (int[] c : cells) {
            corners.add(c[0] + "," + c[1] + "," + c[2]);
        }
        for (int x = 32; x < 48; x++) {
            for (int z = -16; z < 0; z++) {
                for (int y = -64; y < 320; y += 7) {
                    String key = BiomeCells.floor(x) + "," + BiomeCells.floor(y) + "," + BiomeCells.floor(z);
                    assertTrue(corners.contains(key), key);
                }
            }
        }
    }

    @Test
    void floorRoundsDownForNegatives() {
        assertEquals(-4, BiomeCells.floor(-1));
        assertEquals(-8, BiomeCells.floor(-5));
        assertEquals(4, BiomeCells.floor(7));
        assertEquals(0, BiomeCells.floor(0));
    }
}
