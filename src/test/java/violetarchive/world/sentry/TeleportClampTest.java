package violetarchive.world.sentry;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class TeleportClampTest {
    private final int[] home = {100, 64, -20};

    @Test
    void insideRadiusAllowed() {
        assertTrue(TeleportClamp.allowed(home, 100.5, 64, -19.5, 10));
        assertTrue(TeleportClamp.allowed(home, 110.5, 64, -19.5, 10));
        assertTrue(TeleportClamp.allowed(home, 106.5, 70, -15.5, 10));
    }

    @Test
    void outsideRadiusRefused() {
        assertFalse(TeleportClamp.allowed(home, 110.6, 64, -19.5, 10));
        assertFalse(TeleportClamp.allowed(home, 100.5, 75, -19.5, 10));
        assertFalse(TeleportClamp.allowed(home, 108.5, 70, -12.5, 10));
    }

    @Test
    void missingHomeAllowsAll() {
        assertTrue(TeleportClamp.allowed(null, 1e6, 0, 0, 10));
        assertTrue(TeleportClamp.allowed(new int[] {1}, 1e6, 0, 0, 10));
    }
}
