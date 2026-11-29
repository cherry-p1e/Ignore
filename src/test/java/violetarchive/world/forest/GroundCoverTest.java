package violetarchive.world.forest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class GroundCoverTest {
    /**
     * The floor is calm: end stone dominant, one accent (amethyst) in rare,
     * large patches instead of confetti.
     */
    @Test
    void calmEndStoneWithRareLargePatches() {
        int amethyst = 0;
        int sameAsNeighbour = 0;
        int lone = 0;
        int n = 400;
        for (int x = 0; x < n; x++) {
            for (int z = 0; z < n; z++) {
                GroundCover.Cover c = GroundCover.at(42L, x, z);
                if (c == GroundCover.Cover.AMETHYST) {
                    amethyst++;
                    int around = 0;
                    for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                        around += GroundCover.at(42L, x + d[0], z + d[1]) == c ? 1 : 0;
                    }
                    lone += around == 0 ? 1 : 0;
                }
                if (c == GroundCover.at(42L, x + 1, z)) {
                    sameAsNeighbour++;
                }
            }
        }
        int total = n * n;
        assertEquals(2, GroundCover.Cover.values().length, "end stone plus one accent");
        assertTrue(amethyst > total * 0.01 && amethyst < total * 0.06, "rare accent patches: " + amethyst);
        assertTrue(lone < amethyst * 0.05, "no single-block specks: " + lone + " of " + amethyst);
        assertTrue(sameAsNeighbour > total * 0.97, "large patches, few edges: " + sameAsNeighbour);
    }

    @Test
    void deterministic() {
        assertEquals(GroundCover.at(7L, 123, -456), GroundCover.at(7L, 123, -456));
    }
}
