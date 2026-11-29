package violetarchive.world.frost;

import java.util.Map;
import java.util.Random;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.atomic.LongAdder;
import java.util.concurrent.atomic.AtomicBoolean;
import org.bukkit.Material;
import org.bukkit.block.Biome;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Directional;
import org.bukkit.block.data.MultipleFacing;
import org.bukkit.generator.BlockPopulator;
import org.bukkit.generator.LimitedRegion;
import org.bukkit.generator.WorldInfo;
import org.bukkit.plugin.java.JavaPlugin;
import violetarchive.world.forest.AmethystForestPopulator;
import violetarchive.world.forest.BiomeCells;

/**
 * Freezes island undersides while a chunk generates (see {@link FrostGrower}
 * for the design). Runs after the forest populator, on world-generation
 * threads, and touches only the {@link LimitedRegion} it is given. Steps:
 * skip chunks outside the frost field ({@link FrostNoise}) and chunks with an
 * End city in them or their buffer; scan the island bellies in the chunk plus
 * a {@value #MARGIN}-block margin ({@link Underside}); grow crust, rime,
 * fringe, spikes and fungi; paint {@code violetarchive:frozen_underside} into
 * the biome cells under the bellies, from below the longest spike up to just
 * above the underside, never closer than 10 blocks to an island's top.
 */
public final class FrostPopulator extends BlockPopulator {
    /** Columns scanned around the chunk: enough for rim distances and spike roots. */
    static final int MARGIN = 12;
    /** Island bellies are searched below this height. */
    static final int SCAN_TOP = 160;
    /** Biome stays at least this far under an island's top. */
    static final int TOP_CLEARANCE = 10;
    /** Biome reaches this far above the underside. */
    static final int ABOVE_BOTTOM = 4;
    /** A void cell beside a belly looks this far around for it. */
    static final int NEIGHBOUR = 8;

    private final JavaPlugin plugin;
    private final FrostTuning tuning;
    private final Biome biome;
    private final BlockData[] parts;
    private final AtomicBoolean warned = new AtomicBoolean();
    private volatile FrostNoise noise;
    /** Since enable: frozen chunks decorated and what grew there (admin output). */
    private final LongAdder chunks = new LongAdder();
    private final Map<FrostGrower.Formation, LongAdder> totals = new ConcurrentHashMap<>();
    private final ConcurrentLinkedDeque<int[]> recentHeroes = new ConcurrentLinkedDeque<>();
    private final ConcurrentLinkedDeque<int[]> recentFungi = new ConcurrentLinkedDeque<>();

    private static void remember(ConcurrentLinkedDeque<int[]> recent, List<int[]> grown) {
        for (int[] at : grown) {
            recent.addFirst(at);
            while (recent.size() > 32) {
                recent.pollLast();
            }
        }
    }

    public FrostPopulator(JavaPlugin plugin, FrostTuning tuning) {
        this.plugin = plugin;
        this.tuning = tuning;
        this.biome = FrostBiome.biome();
        FrostGrower.Part[] all = FrostGrower.Part.values();
        this.parts = new BlockData[all.length];
        for (FrostGrower.Part part : all) {
            parts[part.ordinal()] = data(part);
        }
    }

    public FrostTuning tuning() {
        return tuning;
    }

    /** The recorded hero spike (of the last 32 grown) nearest to (x, z), or null. */
    public int[] nearestHero(int x, int z) {
        return nearest(recentHeroes, x, z);
    }

    /** The recorded big fungus (of the last 32 grown) nearest to (x, z), or null. */
    public int[] nearestBigFungus(int x, int z) {
        return nearest(recentFungi, x, z);
    }

    private static int[] nearest(ConcurrentLinkedDeque<int[]> recent, int x, int z) {
        int[] best = null;
        long bestD = Long.MAX_VALUE;
        for (int[] h : recent) {
            long dx = h[0] - x;
            long dz = h[2] - z;
            if (dx * dx + dz * dz < bestD) {
                bestD = dx * dx + dz * dz;
                best = h;
            }
        }
        return best;
    }

    /** What the populator grew since the plugin was enabled, for admin output. */
    public String stats() {
        StringBuilder out = new StringBuilder("frozen chunks since start " + chunks.sum());
        for (FrostGrower.Formation kind : FrostGrower.Formation.values()) {
            LongAdder n = totals.get(kind);
            if (n != null) {
                out.append(", ").append(kind.name().toLowerCase(java.util.Locale.ROOT)).append(' ').append(n.sum());
            }
        }
        return out.toString();
    }

    /** The frost field for a world seed (cached; every End world of a server normally shares one seed). */
    public FrostNoise noise(long seed) {
        FrostNoise current = noise;
        if (current == null || current.seed() != seed) {
            current = new FrostNoise(seed, tuning.enabled() ? tuning.coverage() : 0);
            noise = current;
        }
        return current;
    }

    static Material material(FrostGrower.Part part) {
        return switch (part) {
            case SNOW -> Material.SNOW_BLOCK;
            case PACKED_ICE -> Material.PACKED_ICE;
            case BLUE_ICE -> Material.BLUE_ICE;
            case CALCITE -> Material.CALCITE;
            case WHITE_GLASS -> Material.WHITE_STAINED_GLASS;
            case LIGHT_BLUE_GLASS -> Material.LIGHT_BLUE_STAINED_GLASS;
            case END_ROD -> Material.END_ROD;
            case STEM, PALE_CAP, PALE_GILLS -> Material.MUSHROOM_STEM;
            case BROWN_CAP, BROWN_GILLS -> Material.BROWN_MUSHROOM_BLOCK;
            case PEARL_LIGHT -> Material.PEARLESCENT_FROGLIGHT;
        };
    }

    private static BlockData data(FrostGrower.Part part) {
        return material(part).createBlockData(data -> {
            if (part == FrostGrower.Part.END_ROD && data instanceof Directional rod) {
                rod.setFacing(BlockFace.DOWN);
            }
            if ((part == FrostGrower.Part.BROWN_GILLS || part == FrostGrower.Part.PALE_GILLS)
                    && data instanceof MultipleFacing faces) {
                faces.setFace(BlockFace.DOWN, false);
            }
        });
    }

    @Override
    public void populate(WorldInfo worldInfo, Random random, int chunkX, int chunkZ, LimitedRegion region) {
        if (!tuning.enabled()) {
            return;
        }
        FrostNoise field = noise(worldInfo.getSeed());
        if (field.chunkMax(chunkX, chunkZ) <= 0) {
            return;
        }
        if (AmethystForestPopulator.containsCity(worldInfo, region, chunkX, chunkZ)) {
            return;
        }
        int minY = worldInfo.getMinHeight();
        int maxY = worldInfo.getMaxHeight();
        int baseX = chunkX << 4;
        int baseZ = chunkZ << 4;
        Underside u = Underside.scan((x, y, z) -> region.isInRegion(x, y, z) && !region.getType(x, y, z).isAir(),
                baseX - MARGIN, baseZ - MARGIN, 16 + 2 * MARGIN, minY, Math.min(maxY, SCAN_TOP), maxY);
        if (u.islands() == 0) {
            return;
        }
        FrostGrower grower = new FrostGrower(new RegionCanvas(region), field, tuning, minY);
        grower.decorate(chunkX, chunkZ, u);
        chunks.increment();
        grower.grown().forEach((kind, n) -> totals.computeIfAbsent(kind, k -> new LongAdder()).add(n));
        remember(recentHeroes, grower.heroes());
        remember(recentFungi, grower.bigFungi());
        if (biome != null) {
            paintBiome(region, field, u, baseX, baseZ, minY, maxY);
        } else if (warned.compareAndSet(false, true)) {
            plugin.getLogger().warning("violetarchive:frozen_underside is not registered; skipping biome paint");
        }
    }

    private final class RegionCanvas implements FrostGrower.Canvas {
        private final LimitedRegion region;

        RegionCanvas(LimitedRegion region) {
            this.region = region;
        }

        @Override
        public boolean inBounds(int x, int y, int z) {
            return region.isInRegion(x, y, z);
        }

        @Override
        public boolean isAir(int x, int y, int z) {
            return region.getType(x, y, z).isAir();
        }

        @Override
        public boolean isEndStone(int x, int y, int z) {
            return region.getType(x, y, z) == Material.END_STONE;
        }

        @Override
        public void set(int x, int y, int z, FrostGrower.Part part) {
            if (region.isInRegion(x, y, z)) {
                region.setBlockData(x, y, z, parts[part.ordinal()].clone());
            }
        }
    }

    /** Biome cells to paint for one 4x4 cell column: {lowest y, highest y} inclusive, or null. */
    static int[] band(FrostNoise field, Underside u, int x0, int z0, int minY, int maxY, double spikeLength) {
        if (field.intensity(x0 + 2, z0 + 2) < 0.05) {
            return null;
        }
        int low = Integer.MAX_VALUE;
        int ceil = Integer.MAX_VALUE;
        for (int x = x0; x < x0 + 4; x++) {
            for (int z = z0; z < z0 + 4; z++) {
                if (u.island(x, z)) {
                    low = Math.min(low, u.bottom(x, z));
                    ceil = Math.min(ceil, ceiling(u, x, z));
                }
            }
        }
        if (low == Integer.MAX_VALUE) {
            int near = Integer.MIN_VALUE;
            for (int x = x0 - NEIGHBOUR; x < x0 + 4 + NEIGHBOUR; x++) {
                for (int z = z0 - NEIGHBOUR; z < z0 + 4 + NEIGHBOUR; z++) {
                    if (u.island(x, z)) {
                        low = Math.min(low, u.bottom(x, z));
                        near = Math.max(near, ceiling(u, x, z));
                    }
                }
            }
            if (low == Integer.MAX_VALUE) {
                return null;
            }
            ceil = near;
        }
        int depth = 12 + (int) Math.round(30 * spikeLength);
        int from = BiomeCells.floor(Math.max(minY, low - depth));
        int to = Math.min(maxY - 1, ceil);
        return to - from >= BiomeCells.SIZE - 1 ? new int[] {from, to} : null;
    }

    private static int ceiling(Underside u, int x, int z) {
        return Math.min(u.bottom(x, z) + ABOVE_BOTTOM, u.top(x, z) - TOP_CLEARANCE);
    }

    private void paintBiome(LimitedRegion region, FrostNoise field, Underside u, int baseX, int baseZ,
                            int minY, int maxY) {
        for (int x0 = baseX; x0 < baseX + 16; x0 += BiomeCells.SIZE) {
            for (int z0 = baseZ; z0 < baseZ + 16; z0 += BiomeCells.SIZE) {
                int[] band = band(field, u, x0, z0, minY, maxY, tuning.spikeLength());
                if (band == null) {
                    continue;
                }
                // A cell is painted only when it lies wholly inside the band.
                for (int y = band[0]; y + BiomeCells.SIZE - 1 <= band[1]; y += BiomeCells.SIZE) {
                    if (region.isInRegion(x0, y, z0)) {
                        region.setBiome(x0, y, z0, biome);
                    }
                }
            }
        }
    }
}
