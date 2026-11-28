package violetarchive.bound;

import org.bukkit.NamespacedKey;

/**
 * Persistent data keys of the Bound. {@link #ENEMY}, {@link #DRESSED} and
 * {@link #HOME} are the spawn contract shared with the structure templates.
 */
public final class BoundKeys {
    /** STRING on a template mob: "custodian" or "scribe". */
    public static final NamespacedKey ENEMY = key("enemy");
    /** BYTE: equipment and attributes were applied once. */
    public static final NamespacedKey DRESSED = key("dressed");
    /** INTEGER_ARRAY [x, y, z]: the block the Bound guards. */
    public static final NamespacedKey HOME = key("home");
    /** STRING, optional: Bound with the same group fight together (Custodians shield their Scribe). */
    public static final NamespacedKey GROUP = key("group");
    /** STRING on a Page: its Scribe's UUID. */
    public static final NamespacedKey PAGE = key("bound_page");
    /** BYTE on the Custodian's Aegis item. */
    public static final NamespacedKey AEGIS = key("custodians_aegis");

    public static final String CUSTODIAN = "custodian";
    public static final String SCRIBE = "scribe";

    private BoundKeys() {
    }

    private static NamespacedKey key(String path) {
        return new NamespacedKey("violetarchive", path);
    }
}
