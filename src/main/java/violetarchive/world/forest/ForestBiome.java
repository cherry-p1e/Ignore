package violetarchive.world.forest;

import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.block.Biome;
import org.bukkit.block.Block;

/**
 * The datapack biome {@code violetarchive:amethyst_forest}. Custom biomes are
 * registry entries in 26.x, so the biome at a block is compared through the
 * biome registry key rather than an enum constant.
 */
public final class ForestBiome {
    public static final NamespacedKey KEY = new NamespacedKey("violetarchive", "amethyst_forest");

    private ForestBiome() {
    }

    private static Registry<Biome> registry() {
        return RegistryAccess.registryAccess().getRegistry(RegistryKey.BIOME);
    }

    /** The registered biome, or null if the datapack did not load. */
    public static Biome biome() {
        return registry().get(KEY);
    }

    public static boolean is(Biome biome) {
        if (biome == null) {
            return false;
        }
        NamespacedKey key = registry().getKey(biome);
        return KEY.equals(key);
    }

    /** Registry key of a biome as text, for admin output. */
    public static String name(Biome biome) {
        NamespacedKey key = biome == null ? null : registry().getKey(biome);
        return key == null ? "unknown" : key.toString();
    }

    /** True if the block's own biome cell is the amethyst forest. */
    public static boolean contains(Block block) {
        return is(block.getBiome());
    }
}
