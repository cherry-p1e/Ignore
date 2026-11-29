package violetarchive.world.frost;

import violetarchive.world.forest.GroundCover;

/**
 * In-memory stand-in for an outer End island with a real belly: a hilly top
 * around y=64 and an underside that bulges down to about 40 blocks below it
 * in the middle, thinning to a lip at the ragged edge. Chunks are populated
 * the way {@link FrostPopulator} does it (scan, then grow), through canvases
 * that reach only the chunk plus {@code buffer} blocks. Used by the tests and
 * by {@link FrostPreview}.
 */
final class FrostWorld {
    static final int HEIGHT = 128;
    static final int AIR = 0;
    static final int END_STONE = 1;
    /** Codes from here on are {@link FrostGrower.Part} ordinals plus {@code PART}. */
    static final int PART = 2;

    final int chunks;
    /** First chunk of the area (absolute chunk coordinates). */
    final int chunkX0;
    final int chunkZ0;
    final int ox;
    final int oz;
    final int pad;
    final int size;
    final byte[] blocks;
    boolean outOfRegionWrite;
    boolean overwrote;
    /** Set when end stone in the top two blocks of a column was replaced. */
    boolean wroteTop;
    final java.util.Map<FrostGrower.Formation, Integer> grown = new java.util.EnumMap<>(FrostGrower.Formation.class);
    /** Island top per column (before growth), for the top-is-untouched check. */
    final int[] tops;

    FrostWorld(int chunks, int pad, int chunkX0, int chunkZ0) {
        this.chunks = chunks;
        this.chunkX0 = chunkX0;
        this.chunkZ0 = chunkZ0;
        this.ox = chunkX0 << 4;
        this.oz = chunkZ0 << 4;
        this.pad = pad;
        this.size = chunks * 16 + pad * 2;
        this.blocks = new byte[size * size * HEIGHT];
        this.tops = new int[size * size];
        java.util.Arrays.fill(tops, -1);
    }

    boolean contains(int x, int y, int z) {
        return columnIn(x, z) && y >= 0 && y < HEIGHT;
    }

    private boolean columnIn(int x, int z) {
        int lx = x - ox;
        int lz = z - oz;
        return lx >= -pad && lz >= -pad && lx < chunks * 16 + pad && lz < chunks * 16 + pad;
    }

    private int column(int x, int z) {
        return (x - ox + pad) * size + (z - oz + pad);
    }

    private int index(int x, int y, int z) {
        return column(x, z) * HEIGHT + y;
    }

    int get(int x, int y, int z) {
        return contains(x, y, z) ? blocks[index(x, y, z)] : AIR;
    }

    void put(int x, int y, int z, int code) {
        if (contains(x, y, z)) {
            blocks[index(x, y, z)] = (byte) code;
        }
    }

    int top(int x, int z) {
        return columnIn(x, z) ? tops[column(x, z)] : -1;
    }

    static FrostGrower.Part part(int code) {
        return code >= PART ? FrostGrower.Part.values()[code - PART] : null;
    }

    /** An island centred in the area, belly down to ~40 below the top. */
    void island(long seed, double radiusFactor) {
        double center = chunks * 8.0;
        for (int x = ox - pad; x < ox + chunks * 16 + pad; x++) {
            for (int z = oz - pad; z < oz + chunks * 16 + pad; z++) {
                double dx = x - ox - center;
                double dz = z - oz - center;
                double edge = center * radiusFactor + 10 * (GroundCover.noise(seed + 1, x / 13.0, z / 13.0) - 0.5) * 2;
                double dist = Math.sqrt(dx * dx + dz * dz);
                if (dist > edge) {
                    continue;
                }
                int top = 64 + (int) Math.round(5 * GroundCover.noise(seed + 2, x / 24.0, z / 24.0)
                        + 2 * GroundCover.noise(seed + 3, x / 7.0, z / 7.0) - 3);
                double inner = (edge - dist) / edge;
                double belly = 2 + 44 * Math.pow(inner, 0.8)
                        + 6 * (GroundCover.noise(seed + 4, x / 11.0, z / 11.0) - 0.5)
                        + 3 * (GroundCover.noise(seed + 5, x / 4.0, z / 4.0) - 0.5);
                int bottom = Math.max(2, top - (int) Math.round(belly));
                for (int y = bottom; y <= top; y++) {
                    put(x, y, z, END_STONE);
                }
                tops[column(x, z)] = top;
            }
        }
    }

    /** Populates every chunk, in a shuffled order. */
    void populate(FrostNoise noise, FrostTuning tuning, int buffer, java.util.Random order) {
        java.util.List<int[]> list = new java.util.ArrayList<>();
        for (int cx = 0; cx < chunks; cx++) {
            for (int cz = 0; cz < chunks; cz++) {
                list.add(new int[] {chunkX0 + cx, chunkZ0 + cz});
            }
        }
        java.util.Collections.shuffle(list, order);
        for (int[] c : list) {
            populateChunk(noise, tuning, c[0], c[1], buffer);
        }
    }

    FrostGrower populateChunk(FrostNoise noise, FrostTuning tuning, int chunkX, int chunkZ, int buffer) {
        int baseX = chunkX << 4;
        int baseZ = chunkZ << 4;
        FrostGrower.Canvas canvas = canvas(baseX - buffer, baseZ - buffer, baseX + 16 + buffer, baseZ + 16 + buffer);
        int margin = Math.min(FrostPopulator.MARGIN, buffer);
        Underside u = Underside.scan((x, y, z) -> canvas.inBounds(x, y, z) && get(x, y, z) != AIR,
                baseX - margin, baseZ - margin, 16 + 2 * margin, 0, HEIGHT, HEIGHT);
        FrostGrower grower = new FrostGrower(canvas, noise, tuning, 0);
        if (u.islands() > 0) {
            grower.decorate(chunkX, chunkZ, u);
            grower.grown().forEach((k, v) -> grown.merge(k, v, Integer::sum));
        }
        return grower;
    }

    FrostGrower.Canvas canvas(int minX, int minZ, int maxX, int maxZ) {
        return new FrostGrower.Canvas() {
            @Override
            public boolean inBounds(int x, int y, int z) {
                return x >= minX && x < maxX && z >= minZ && z < maxZ && contains(x, y, z);
            }

            @Override
            public boolean isAir(int x, int y, int z) {
                return get(x, y, z) == AIR;
            }

            @Override
            public boolean isEndStone(int x, int y, int z) {
                return get(x, y, z) == END_STONE;
            }

            @Override
            public void set(int x, int y, int z, FrostGrower.Part part) {
                if (!inBounds(x, y, z)) {
                    outOfRegionWrite = true;
                    return;
                }
                int was = get(x, y, z);
                if (was != AIR && !(was == END_STONE && part.ice())) {
                    overwrote = true;
                }
                int t = top(x, z);
                if (t >= 0 && was == END_STONE && y > t - 2) {
                    wroteTop = true;
                }
                put(x, y, z, PART + part.ordinal());
            }
        };
    }

    /** First chunk {x, z} of a {@code chunks}-wide area that is fully frozen, searched outward from (startX, startZ). */
    static int[] frozenArea(FrostNoise noise, int chunks, int startX, int startZ) {
        for (int r = 0; r < 400; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) {
                        continue;
                    }
                    int cx = startX + dx * 4;
                    int cz = startZ + dz * 4;
                    if (frozen(noise, cx, cz, chunks)) {
                        return new int[] {cx, cz};
                    }
                }
            }
        }
        throw new IllegalStateException("no frozen area");
    }

    private static boolean frozen(FrostNoise noise, int cx, int cz, int chunks) {
        for (int x = -16; x <= chunks * 16 + 16; x += 8) {
            for (int z = -16; z <= chunks * 16 + 16; z += 8) {
                if (noise.intensity((cx << 4) + x, (cz << 4) + z) < 0.98) {
                    return false;
                }
            }
        }
        return true;
    }
}
