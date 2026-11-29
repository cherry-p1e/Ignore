package violetarchive.world.forest;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * In-memory stand-in for the End around a forest: an end-stone island with a
 * ragged void edge, populated chunk by chunk the way the real populator does
 * it (ground cover, then {@link ForestGrower}) through a canvas that only
 * reaches the chunk plus {@code buffer} blocks, like a {@code LimitedRegion}.
 * Used by {@link ForestGrowerTest} and the offline renderer {@link ForestPreview}.
 */
final class PreviewWorld {
    static final int HEIGHT = 128;
    static final int AIR = 0;
    static final int END_STONE = 1;
    /** Codes above this are {@code ForestGrower.Part} ordinals plus {@code PART}. */
    static final int PART = 2;
    /** A vanilla chorus plant block. */
    static final int CHORUS = 100;

    final int chunks;
    final int pad;
    final int size;
    final byte[] blocks;
    final byte[] faces;
    /** Set when a canvas was written outside its region. */
    /** Undergrowth pieces placed by {@link #populate}. */
    final List<Undergrowth.Piece> pieces = new ArrayList<>();
    boolean outOfRegionWrite;
    /** Set when a crystal was placed with nothing solid behind it. */
    boolean looseCrystal;
    /** Set when a canvas write replaced something other than air. */
    boolean overwrote;
    /** Chunks that are not forest (their chorus stays); all others are forest. */
    final java.util.Set<Long> notForest = new java.util.HashSet<>();
    /** Trees grown so far, by species. */
    final java.util.Map<ForestGrower.Species, Integer> grown = new java.util.EnumMap<>(ForestGrower.Species.class);

    PreviewWorld(int chunks, int pad) {
        this.chunks = chunks;
        this.pad = pad;
        this.size = chunks * 16 + pad * 2;
        this.blocks = new byte[size * size * HEIGHT];
        this.faces = new byte[size * size * HEIGHT];
    }

    boolean contains(int x, int y, int z) {
        return x >= -pad && z >= -pad && x < chunks * 16 + pad && z < chunks * 16 + pad && y >= 0 && y < HEIGHT;
    }

    private int index(int x, int y, int z) {
        return ((x + pad) * size + (z + pad)) * HEIGHT + y;
    }

    int get(int x, int y, int z) {
        return contains(x, y, z) ? blocks[index(x, y, z)] : AIR;
    }

    int face(int x, int y, int z) {
        return contains(x, y, z) ? faces[index(x, y, z)] : 0;
    }

    void put(int x, int y, int z, int code, int face) {
        if (contains(x, y, z)) {
            blocks[index(x, y, z)] = (byte) code;
            faces[index(x, y, z)] = (byte) face;
        }
    }

    static boolean solid(int code) {
        return code == END_STONE || code == CHORUS
                || (code >= PART && code < CHORUS && ForestGrower.Part.values()[code - PART].solid);
    }

    boolean forestChunk(int chunkX, int chunkZ) {
        return !notForest.contains(((long) chunkX << 32) | (chunkZ & 0xFFFFFFFFL));
    }

    /**
     * A small chorus plant rooted on the ground at (x, z): a stalk, one
     * branch sideways along +x and up, a flower-like tip. Returns false if
     * there is no ground.
     */
    boolean chorus(int x, int z, int stalk) {
        int y = topEndStone(x, z);
        if (y < 0) {
            return false;
        }
        for (int i = 1; i <= stalk; i++) {
            put(x, y + i, z, CHORUS, 0);
        }
        for (int i = 1; i <= 3; i++) {
            put(x + i, y + stalk, z, CHORUS, 0);
        }
        for (int i = 1; i <= 2; i++) {
            put(x + 3, y + stalk + i, z, CHORUS, 0);
        }
        return true;
    }

    /** An end-stone island around y=60 with gentle hills and a ragged void edge. */
    void island(long seed) {
        double center = chunks * 8.0;
        for (int x = -pad; x < chunks * 16 + pad; x++) {
            for (int z = -pad; z < chunks * 16 + pad; z++) {
                double dx = x - center;
                double dz = z - center;
                double edge = center * 0.92 + 9 * (GroundCover.noise(seed + 1, x / 11.0, z / 11.0) - 0.5) * 2;
                double dist = Math.sqrt(dx * dx + dz * dz);
                if (dist > edge) {
                    continue;
                }
                int top = 60 + (int) Math.round(6 * GroundCover.noise(seed + 2, x / 24.0, z / 24.0)
                        + 2 * GroundCover.noise(seed + 3, x / 7.0, z / 7.0) - 4);
                int depth = 4 + (int) ((edge - dist) / 2);
                for (int y = Math.max(1, top - depth); y <= top; y++) {
                    put(x, y, z, END_STONE, 0);
                }
            }
        }
    }

    /** Populates every chunk in a shuffled order, like chunks generating around a player. */
    void populate(long seed, int buffer, Random order) {
        List<int[]> list = new ArrayList<>();
        for (int cx = 0; cx < chunks; cx++) {
            for (int cz = 0; cz < chunks; cz++) {
                list.add(new int[] {cx, cz});
            }
        }
        java.util.Collections.shuffle(list, order);
        for (int[] chunk : list) {
            populateChunk(seed, chunk[0], chunk[1], buffer);
        }
    }

    /** Mirrors {@code AmethystForestPopulator.populate} after the forest and city checks. */
    ForestGrower populateChunk(long seed, int chunkX, int chunkZ, int buffer) {
        int baseX = chunkX << 4;
        int baseZ = chunkZ << 4;
        if (!forestChunk(chunkX, chunkZ)) {
            return null;
        }
        ForestGrower grower = new ForestGrower(canvas(baseX - buffer, baseZ - buffer, baseX + 16 + buffer,
                baseZ + 16 + buffer), seed);
        grower.clearChorus(chunkX, chunkZ, 0, HEIGHT);
        List<int[]> surface = new ArrayList<>();
        for (int x = baseX; x < baseX + 16; x++) {
            for (int z = baseZ; z < baseZ + 16; z++) {
                int y = topEndStone(x, z);
                if (y < 0) {
                    continue;
                }
                if (GroundCover.at(seed, x, z) == GroundCover.Cover.AMETHYST) {
                    put(x, y, z, PART + ForestGrower.Part.AMETHYST.ordinal(), 0);
                }
                if (get(x, y + 1, z) == AIR) {
                    surface.add(new int[] {x, y, z});
                }
            }
        }
        if (surface.size() >= 16) {
            grower.grow(chunkX, chunkZ, surface);
            grower.grown().forEach((kind, count) -> grown.merge(kind, count, Integer::sum));
            pieces.addAll(grower.undergrowth());
        }
        return grower;
    }

    /** Mirrors the populator: the top end stone, or an amethyst shed block lying on it with air above. */
    private int topEndStone(int x, int z) {
        int amethyst = PART + ForestGrower.Part.AMETHYST.ordinal();
        for (int y = HEIGHT - 1; y >= 0; y--) {
            int code = get(x, y, z);
            if (code == END_STONE) {
                return y;
            }
            if (code == amethyst && get(x, y - 1, z) == END_STONE && get(x, y + 1, z) == AIR) {
                return y;
            }
        }
        return -1;
    }

    /** A canvas limited to x in [minX, maxX) and z in [minZ, maxZ). */
    ForestGrower.Canvas canvas(int minX, int minZ, int maxX, int maxZ) {
        return new ForestGrower.Canvas() {
            @Override
            public boolean inBounds(int x, int y, int z) {
                return x >= minX && x < maxX && z >= minZ && z < maxZ && y >= 0 && y < HEIGHT && contains(x, y, z);
            }

            @Override
            public boolean isAir(int x, int y, int z) {
                return get(x, y, z) == AIR;
            }

            @Override
            public boolean isSolid(int x, int y, int z) {
                return solid(get(x, y, z));
            }

            @Override
            public boolean isChorus(int x, int y, int z) {
                return get(x, y, z) == CHORUS;
            }

            @Override
            public boolean isForestChunk(long seed, int chunkX, int chunkZ) {
                return forestChunk(chunkX, chunkZ);
            }

            @Override
            public void clear(int x, int y, int z) {
                if (!inBounds(x, y, z)) {
                    outOfRegionWrite = true;
                    return;
                }
                if (get(x, y, z) != CHORUS) {
                    overwrote = true;
                }
                put(x, y, z, AIR, 0);
            }

            @Override
            public void set(int x, int y, int z, ForestGrower.Part part, ForestGrower.Face facing) {
                if (!inBounds(x, y, z)) {
                    outOfRegionWrite = true;
                    return;
                }
                if (part.attached()
                        && !solid(get(x - facing.dx, y - facing.dy, z - facing.dz))) {
                    looseCrystal = true;
                }
                if (get(x, y, z) != AIR) {
                    overwrote = true;
                }
                put(x, y, z, PART + part.ordinal(), facing.ordinal());
            }

            @Override
            public boolean isGround(int x, int y, int z) {
                int code = get(x, y, z);
                return code == END_STONE || code == PART + ForestGrower.Part.AMETHYST.ordinal()
                        || code == PART + ForestGrower.Part.CALCITE.ordinal();
            }

            @Override
            public void ground(int x, int y, int z, ForestGrower.Part part) {
                if (!inBounds(x, y, z)) {
                    outOfRegionWrite = true;
                    return;
                }
                if (get(x, y, z) == END_STONE) {
                    put(x, y, z, PART + part.ordinal(), 0);
                }
            }
        };
    }
}
