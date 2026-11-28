package violetarchive.structure;

import org.bukkit.NamespacedKey;

/**
 * Persistent data keys that only the structure module writes. The shared
 * contract keys ({@code lock_id}, {@code watcher}, {@code sentry}) live in
 * {@link violetarchive.Keys}.
 */
public final class StructureKeys {
    /**
     * INTEGER_ARRAY {@code [x, y, z]} on a guard shulker: the block it was
     * placed on by world generation. Other modules read it (leash, teleport limit).
     */
    public static final NamespacedKey HOME = key("home");
    /**
     * BYTE on a template chest: 1 = library vault, 2 = tower chest. Written by
     * {@code generate_pack.py}; it means "this chest must be sealed" and is
     * removed together with the seal.
     */
    public static final NamespacedKey SEAL_SLOT = key("seal_slot");
    /** BYTE on a template shulker: 1 = Purpur Watcher, 2 = Archive Sentry. */
    public static final NamespacedKey GUARD_SLOT = key("guard_slot");
    /**
     * STRING on a template mob ({@code custodian}, {@code scribe}): the Bound
     * enemy it is. Written by {@code generate_pack.py}; the enemy module dresses
     * any mob carrying it (DESIGN 2.1, spawn contract).
     */
    public static final NamespacedKey ENEMY = key("enemy");
    /** World PDC container: lock id -> INTEGER_ARRAY chest position. */
    public static final NamespacedKey SEALS = key("seals");
    /** World PDC container: lock id -> INTEGER_ARRAY where the guard died. */
    public static final NamespacedKey KEY_HOMES = key("key_homes");

    private StructureKeys() {
    }

    private static NamespacedKey key(String path) {
        return new NamespacedKey("violetarchive", path);
    }
}
