package violetarchive.world.forest;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import org.bukkit.Material;
import org.bukkit.block.Biome;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.Axis;
import org.bukkit.block.data.Directional;
import org.bukkit.block.data.Orientable;
import org.bukkit.generator.BlockPopulator;
import org.bukkit.generator.LimitedRegion;
import org.bukkit.generator.WorldInfo;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Paints and builds the amethyst forest while a chunk generates. Runs on
 * world-generation threads, so it touches only the {@link LimitedRegion} it is
 * given and never keeps it. The forest decision is the deterministic
 * {@link ForestNoise}; saved chunks are not decorated again.
 */
public final class AmethystForestPopulator extends BlockPopulator {
    /** What the forest grows; a column topped by these may hide end stone below. */
    private static final Set<Material> GROWN = grown();
    /** How far under a column's top to look through trees for the ground. */
    private static final int TREE_DEPTH = 40;
    /** Column scan step; End island tops are much thicker than this. */
    private static final int SCAN_STRIDE = 4;
    /** City check: one sampled column every this many blocks on each axis. */
    private static final int CITY_SAMPLE = 3;
    /** City check: how far under a column's top to look for purpur. */
    private static final int CITY_DEPTH = 8;

    private final JavaPlugin plugin;
    private final Biome biome;
    /** Block data per {@link GroundCover.Cover}; null keeps the end stone. */
    private final BlockData[] covers;
    /** Block data per {@link ForestGrower.Part} and {@link ForestGrower.Face}. */
    private final BlockData[][] parts;
    private final AtomicBoolean warned = new AtomicBoolean();
    /** Density of the crystal undergrowth at tree feet (config {@code world.forest.undergrowth}). */
    private final double undergrowth;

    public AmethystForestPopulator(JavaPlugin plugin, double undergrowth) {
        this.plugin = plugin;
        this.undergrowth = undergrowth;
        this.biome = ForestBiome.biome();
        GroundCover.Cover[] kinds = GroundCover.Cover.values();
        this.covers = new BlockData[kinds.length];
        for (GroundCover.Cover cover : kinds) {
            ForestGrower.Part part = groundPart(cover);
            covers[cover.ordinal()] = part == null ? null : material(part).createBlockData();
        }
        ForestGrower.Part[] all = ForestGrower.Part.values();
        ForestGrower.Face[] faces = ForestGrower.Face.values();
        this.parts = new BlockData[all.length][faces.length];
        for (ForestGrower.Part part : all) {
            for (ForestGrower.Face face : faces) {
                BlockFace facing = BlockFace.valueOf(face.name());
                parts[part.ordinal()][face.ordinal()] = material(part).createBlockData(data -> {
                    if (data instanceof Directional directional && directional.getFaces().contains(facing)) {
                        directional.setFacing(facing);
                    }
                    if (data instanceof Orientable orientable) {
                        orientable.setAxis(face.dx != 0 ? Axis.X : face.dz != 0 ? Axis.Z : Axis.Y);
                    }
                });
            }
        }
    }

    private static Set<Material> grown() {
        Set<Material> set = EnumSet.of(Material.CHORUS_PLANT, Material.CHORUS_FLOWER);
        for (ForestGrower.Part part : ForestGrower.Part.values()) {
            set.add(material(part));
        }
        return set;
    }

    private static ForestGrower.Part groundPart(GroundCover.Cover cover) {
        return switch (cover) {
            case END_STONE -> null;
            case AMETHYST -> ForestGrower.Part.AMETHYST;
        };
    }

    private static Material material(ForestGrower.Part part) {
        return switch (part) {
            case CALCITE -> Material.CALCITE;
            case DEEPSLATE -> Material.DEEPSLATE;
            case BLACKSTONE -> Material.BLACKSTONE;
            case PEARL_LIGHT -> Material.PEARLESCENT_FROGLIGHT;
            case AMETHYST -> Material.AMETHYST_BLOCK;
            case BUDDING -> Material.BUDDING_AMETHYST;
            case SMALL_BUD -> Material.SMALL_AMETHYST_BUD;
            case MEDIUM_BUD -> Material.MEDIUM_AMETHYST_BUD;
            case LARGE_BUD -> Material.LARGE_AMETHYST_BUD;
            case CLUSTER -> Material.AMETHYST_CLUSTER;
            case END_ROD -> Material.END_ROD;
        };
    }

    @Override
    public void populate(WorldInfo worldInfo, Random random, int chunkX, int chunkZ, LimitedRegion region) {
        if (!ForestNoise.isForestChunk(worldInfo.getSeed(), chunkX, chunkZ)) {
            return;
        }
        if (containsCity(worldInfo, region, chunkX, chunkZ)) {
            return;
        }
        int baseX = chunkX << 4;
        int baseZ = chunkZ << 4;
        int minY = worldInfo.getMinHeight();
        int maxY = worldInfo.getMaxHeight();
        if (biome != null) {
            paintBiome(region, chunkX, chunkZ, minY, maxY);
        } else if (warned.compareAndSet(false, true)) {
            plugin.getLogger().warning("violetarchive:amethyst_forest is not registered; skipping biome paint");
        }
        ForestGrower grower = new ForestGrower(new RegionCanvas(region), worldInfo.getSeed(), undergrowth);
        grower.clearChorus(chunkX, chunkZ, minY, maxY);
        List<int[]> surface = new ArrayList<>();
        for (int x = baseX; x < baseX + 16; x++) {
            for (int z = baseZ; z < baseZ + 16; z++) {
                int y = topEndStone(region, minY, maxY, x, z);
                if (y == ColumnScan.NONE) {
                    continue;
                }
                BlockData cover = covers[GroundCover.at(worldInfo.getSeed(), x, z).ordinal()];
                if (cover != null) {
                    region.setBlockData(x, y, z, cover.clone());
                }
                if (region.isInRegion(x, y + 1, z) && region.getType(x, y + 1, z).isAir()) {
                    surface.add(new int[] {x, y, z});
                }
            }
        }
        if (surface.size() < 16) {
            return;
        }
        grower.grow(chunkX, chunkZ, surface);
    }

    /** The grower's view of the region: every read and write is bounds-checked by the grower. */
    private final class RegionCanvas implements ForestGrower.Canvas {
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
        public boolean isSolid(int x, int y, int z) {
            return region.getType(x, y, z).isSolid();
        }

        @Override
        public boolean isChorus(int x, int y, int z) {
            Material type = region.getType(x, y, z);
            return type == Material.CHORUS_PLANT || type == Material.CHORUS_FLOWER;
        }

        @Override
        public void clear(int x, int y, int z) {
            if (region.isInRegion(x, y, z)) {
                region.setType(x, y, z, Material.AIR);
            }
        }

        @Override
        public void set(int x, int y, int z, ForestGrower.Part part, ForestGrower.Face facing) {
            if (region.isInRegion(x, y, z)) {
                region.setBlockData(x, y, z, parts[part.ordinal()][facing.ordinal()].clone());
            }
        }

        @Override
        public boolean isGround(int x, int y, int z) {
            Material type = region.getType(x, y, z);
            return type == Material.END_STONE || type == Material.AMETHYST_BLOCK || type == Material.CALCITE;
        }

        @Override
        public void ground(int x, int y, int z, ForestGrower.Part part) {
            if (region.isInRegion(x, y, z) && region.getType(x, y, z) == Material.END_STONE) {
                region.setBlockData(x, y, z, parts[part.ordinal()][ForestGrower.Face.UP.ordinal()].clone());
            }
        }
    }

    /**
     * Paints the whole chunk, void and chorus columns included, so fog and
     * ambient particles do not flicker at island edges. One write per 4x4x4
     * biome cell instead of one per block.
     */
    private void paintBiome(LimitedRegion region, int chunkX, int chunkZ, int minY, int maxY) {
        for (int[] cell : BiomeCells.chunkCells(chunkX, chunkZ, minY, maxY)) {
            if (region.isInRegion(cell[0], cell[1], cell[2])) {
                region.setBiome(cell[0], cell[1], cell[2], biome);
            }
        }
    }

    /**
     * The top end stone of a column, skipping air and chorus. The height map
     * of a chunk still being generated is not reliable (it reports the
     * minimum height), so the column is scanned in strides of four. A tree
     * that a neighbouring chunk grew over this column is looked through, so
     * the ground under its crown is still covered. An amethyst shed block
     * a neighbouring tree laid on end stone counts as the ground itself.
     */
    private static int topEndStone(LimitedRegion region, int minY, int maxY, int x, int z) {
        int y = ColumnScan.top(minY, maxY, SCAN_STRIDE, at -> {
            if (!region.isInRegion(x, at, z)) {
                return false;
            }
            Material type = region.getType(x, at, z);
            return !type.isAir() && type != Material.CHORUS_PLANT && type != Material.CHORUS_FLOWER;
        });
        if (y == ColumnScan.NONE) {
            return ColumnScan.NONE;
        }
        int floor = Math.max(minY, y - TREE_DEPTH);
        for (; y >= floor && region.isInRegion(x, y, z); y--) {
            Material type = region.getType(x, y, z);
            if (type == Material.END_STONE) {
                return y;
            }
            if (type == Material.AMETHYST_BLOCK && region.isInRegion(x, y - 1, z)
                    && region.getType(x, y - 1, z) == Material.END_STONE
                    && region.isInRegion(x, y + 1, z) && region.getType(x, y + 1, z).isAir()) {
                return y;
            }
            if (!type.isAir() && !GROWN.contains(type)) {
                return ColumnScan.NONE;
            }
        }
        return ColumnScan.NONE;
    }

    /**
     * True if an End city (or any purpur build) stands in this chunk or its
     * buffer. Samples every fourth column, finds that column's top and checks
     * only the few blocks just under it: city roofs and walls are what a top
     * scan meets first, so the deep island interior is never read.
     */
    public static boolean containsCity(WorldInfo worldInfo, LimitedRegion region, int chunkX, int chunkZ) {
        int buffer = region.getBuffer();
        int minX = (chunkX << 4) - buffer;
        int maxX = (chunkX << 4) + 16 + buffer;
        int minZ = (chunkZ << 4) - buffer;
        int maxZ = (chunkZ << 4) + 16 + buffer;
        int minY = worldInfo.getMinHeight();
        int maxY = worldInfo.getMaxHeight();
        for (int x = minX + 1; x < maxX; x += CITY_SAMPLE) {
            for (int z = minZ + 1; z < maxZ; z += CITY_SAMPLE) {
                final int cx = x;
                final int cz = z;
                int top = ColumnScan.top(minY, maxY, SCAN_STRIDE,
                        at -> region.isInRegion(cx, at, cz) && !region.getType(cx, at, cz).isAir());
                if (top == ColumnScan.NONE) {
                    continue;
                }
                for (int y = top; y >= Math.max(minY, top - CITY_DEPTH); y--) {
                    if (region.isInRegion(x, y, z) && isCityBlock(region.getType(x, y, z))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean isCityBlock(Material type) {
        return type == Material.PURPUR_BLOCK
                || type == Material.PURPUR_PILLAR
                || type == Material.PURPUR_STAIRS
                || type == Material.PURPUR_SLAB
                || type == Material.MAGENTA_STAINED_GLASS
                || type == Material.END_STONE_BRICKS;
    }
}
