package violetarchive.structure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class KeySongTest {
    @Test
    void pitchRisesAsTheHolderApproaches() {
        float far = KeySong.pitch(47, 48);
        float mid = KeySong.pitch(24, 48);
        float near = KeySong.pitch(1, 48);
        assertTrue(far > 0 && far < mid && mid < near);
        assertEquals(KeySong.HIGH, KeySong.pitch(0, 48), 1e-6);
        assertEquals(KeySong.LOW, KeySong.pitch(48, 48), 1e-6);
        assertEquals(1.25f, KeySong.pitch(24, 48), 1e-6);
    }

    @Test
    void silentOutsideTheRange() {
        assertTrue(KeySong.pitch(48.01, 48) < 0);
        assertTrue(KeySong.pitch(Double.NaN, 48) < 0);
        assertTrue(KeySong.pitch(-1, 48) < 0);
        assertTrue(KeySong.pitch(5, 0) < 0);
        assertEquals(0f, KeySong.volume(100, 48));
        assertTrue(KeySong.volume(2, 48) > KeySong.volume(40, 48));
    }
}
