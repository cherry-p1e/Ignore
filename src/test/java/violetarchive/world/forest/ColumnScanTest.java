package violetarchive.world.forest;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class ColumnScanTest {
    @Test
    void findsExactTopWithStride() {
        for (int top = 0; top < 64; top++) {
            int t = top;
            assertEquals(top, ColumnScan.top(0, 256, 4, y -> y <= t),
                    "top " + top);
        }
    }

    @Test
    void islandWithAirBelow() {
        assertEquals(70, ColumnScan.top(0, 256, 4, y -> y >= 55 && y <= 70));
        assertEquals(ColumnScan.NONE, ColumnScan.top(0, 256, 4, y -> false));
        assertEquals(0, ColumnScan.top(0, 256, 4, y -> y == 0));
        assertEquals(-64, ColumnScan.top(-64, 320, 4, y -> y == -64));
    }

    @Test
    void layersThickerThanTheStrideAreNeverMissed() {
        for (int bottom = 40; bottom < 48; bottom++) {
            int b = bottom;
            assertEquals(b + 3, ColumnScan.top(0, 256, 4, y -> y >= b && y <= b + 3), "bottom " + b);
        }
    }

    @Test
    void strideOneIsAFullScan() {
        assertEquals(200, ColumnScan.top(0, 256, 1, y -> y == 200 || y == 50));
    }
}
