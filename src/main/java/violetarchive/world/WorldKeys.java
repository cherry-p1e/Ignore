package violetarchive.world;

import org.bukkit.NamespacedKey;

/**
 * Persistent data keys owned by the world module. The sentry marker itself is
 * the shared {@link violetarchive.Keys#SENTRY}.
 */
public final class WorldKeys {
    /** BYTE on an Endermite that is a Shardling. */
    public static final NamespacedKey SHARDLING = key("shardling");
    /** INTEGER_ARRAY {x, y, z} on an Archive Sentry: the block it guards from. Written by the structure module or by us. */
    public static final NamespacedKey HOME = key("home");
    /** BYTE on a shulker bullet fired by a sentry's telegraphed bolt. */
    public static final NamespacedKey SENTRY_BOLT = key("sentry_bolt");
    /** BYTE on a shulker bullet a player knocked back at its sentry. */
    public static final NamespacedKey REFLECTED = key("reflected");

    private WorldKeys() {
    }

    private static NamespacedKey key(String path) {
        return new NamespacedKey("violetarchive", path);
    }
}
