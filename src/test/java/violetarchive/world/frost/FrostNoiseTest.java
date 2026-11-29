package violetarchive.world.frost;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class FrostNoiseTest {
    private static final long SEED = -6959138535732708688L;

    @Test
    void coversAboutTheConfiguredShare() {
        for (double coverage : new double[] {0.1, 0.22, 0.4}) {
            FrostNoise noise = new FrostNoise(SEED, coverage);
            int frozen = 0;
            int total = 0;
            for (int x = -40000; x <= 40000; x += 211) {
                for (int z = -40000; z <= 40000; z += 197) {
                    if ((long) x * x + (long) z * z < 2000L * 2000L) {
                        continue;
                    }
                    total++;
                    if (noise.intensity(x, z) > 0) {
                        frozen++;
                    }
                }
            }
            double share = frozen / (double) total;
            assertTrue(Math.abs(share - coverage) < 0.06, "coverage " + coverage + " gave " + share);
        }
    }

    @Test
    void neverNearTheCentralIsland() {
        FrostNoise noise = new FrostNoise(SEED, 1.0);
        for (int x = -1024; x <= 1024; x += 16) {
            for (int z = -1024; z <= 1024; z += 16) {
                if ((long) x * x + (long) z * z <= 1024L * 1024L) {
                    assertEquals(0.0, noise.intensity(x, z), "at " + x + " " + z);
                }
            }
        }
        assertEquals(0.0, new FrostNoise(SEED, 0.0).intensity(50000, 50000));
    }

    @Test
    void fadesInsteadOfStopping() {
        FrostNoise noise = new FrostNoise(SEED, 0.22);
        double worst = 0;
        int partial = 0;
        for (int x = 20000; x < 26000; x += 3) {
            double a = noise.intensity(x, 7000);
            double b = noise.intensity(x + 1, 7000);
            worst = Math.max(worst, Math.abs(a - b));
            if (a > 0.05 && a < 0.95) {
                partial++;
            }
        }
        assertTrue(worst < 0.15, "intensity jumps by " + worst + " between neighbouring blocks");
        assertTrue(partial > 0, "no fade zone crossed");
    }

    @Test
    void deterministicPerSeed() {
        FrostNoise a = new FrostNoise(SEED, 0.22);
        FrostNoise b = new FrostNoise(SEED, 0.22);
        FrostNoise other = new FrostNoise(SEED + 1, 0.22);
        boolean differs = false;
        for (int x = 3000; x < 60000; x += 997) {
            assertEquals(a.intensity(x, -x / 2), b.intensity(x, -x / 2));
            differs |= a.intensity(x, -x / 2) != other.intensity(x, -x / 2);
        }
        assertTrue(differs, "another seed should freeze other places");
    }
}
