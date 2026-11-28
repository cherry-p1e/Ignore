package violetarchive.world.forest;

import java.util.ArrayList;
import java.util.List;

/**
 * Biome storage math. The game stores one biome per 4x4x4 cell, so painting
 * every block of a column writes the same cell four times per axis. These
 * helpers list one corner per cell instead.
 */
public final class BiomeCells {
    /** Edge length of one biome cell in blocks. */
    public static final int SIZE = 4;

    private BiomeCells() {
    }

    /** The lowest multiple of {@link #SIZE} that is not above {@code value}. */
    public static int floor(int value) {
        return Math.floorDiv(value, SIZE) * SIZE;
    }

    /**
     * One {x, y, z} corner per biome cell of the chunk, from {@code minY}
     * (inclusive) to {@code maxY} (exclusive). A chunk has 4x4 cell columns.
     */
    public static List<int[]> chunkCells(int chunkX, int chunkZ, int minY, int maxY) {
        int baseX = chunkX << 4;
        int baseZ = chunkZ << 4;
        int lowY = floor(minY);
        List<int[]> cells = new ArrayList<>();
        for (int x = baseX; x < baseX + 16; x += SIZE) {
            for (int z = baseZ; z < baseZ + 16; z += SIZE) {
                for (int y = lowY; y < maxY; y += SIZE) {
                    cells.add(new int[] {x, y, z});
                }
            }
        }
        return cells;
    }
}
