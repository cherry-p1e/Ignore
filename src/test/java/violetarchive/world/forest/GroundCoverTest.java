package violetarchive.world.forest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class GroundCoverTest {
    @Test
    void mostlyEndStoneWithClumps() {
        int stone = 0;
        int calcite = 0;
        int amethyst = 0;
        int sameAsNeighbour = 0;
        for (int x = 0; x < 200; x++) {
            for (int z = 0; z < 200; z++) {
                GroundCover.Cover c = GroundCover.at(42L, x, z);
                switch (c) {
                    case END_STONE -> stone++;
                    case CALCITE -> calcite++;
                    case AMETHYST -> amethyst++;
                }
                if (c == GroundCover.at(42L, x + 1, z)) {
                    sameAsNeighbour++;
                }
            }
        }
        int total = 200 * 200;
        assertTrue(stone > total * 0.4, "end stone stays common: " + stone);
        assertTrue(calcite > total * 0.1, "calcite rims and specks: " + calcite);
        assertTrue(calcite < total * 0.3, "no large bright calcite fields: " + calcite);
        assertTrue(amethyst > total * 0.02 && amethyst < total * 0.25, "amethyst is the rare top: " + amethyst);
        assertTrue(sameAsNeighbour > total * 0.7, "patches clump instead of alternating: " + sameAsNeighbour);
    }

    @Test
    void deterministic() {
        assertEquals(GroundCover.at(7L, 123, -456), GroundCover.at(7L, 123, -456));
    }
}
