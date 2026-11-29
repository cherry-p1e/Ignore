package violetarchive.world.frost;

import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.block.Biome;

/**
 * The datapack biome {@code violetarchive:frozen_underside}, painted only in
 * the volume under (and just around) frozen island bellies, so the island's
 * top keeps its own biome.
 */
public final class FrostBiome {
    public static final NamespacedKey KEY = new NamespacedKey("violetarchive", "frozen_underside");

    private FrostBiome() {
    }

    private static Registry<Biome> registry() {
        return RegistryAccess.registryAccess().getRegistry(RegistryKey.BIOME);
    }

    /** The registered biome, or null if the datapack did not load. */
    public static Biome biome() {
        return registry().get(KEY);
    }

    public static boolean is(Biome biome) {
        return biome != null && KEY.equals(registry().getKey(biome));
    }
}
