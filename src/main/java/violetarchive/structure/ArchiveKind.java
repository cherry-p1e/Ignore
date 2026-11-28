package violetarchive.structure;

import org.bukkit.NamespacedKey;
import violetarchive.Keys;

/**
 * The two guarded archives. Each has one sealed chest and one guard shulker
 * that share a lock id.
 */
public enum ArchiveKind {
    /** Library: vault chest behind the reading hall, Purpur Watcher on the courtyard dais (~29 blocks away). */
    LIBRARY("violetarchive:library", "violetarchive:archive/vault", Keys.WATCHER, (byte) 1, 36, "Purpur Watcher"),
    /** Tower: chest under the roof canopy, Archive Sentry in the middle of the roof (~4 blocks away). */
    TOWER("violetarchive:tower", "violetarchive:archive/tower", Keys.SENTRY, (byte) 2, 8, "Archive Sentry");

    private final String structure;
    private final String lootTable;
    private final NamespacedKey guardMark;
    private final byte slot;
    private final int pairRange;
    private final String guardName;

    ArchiveKind(String structure, String lootTable, NamespacedKey guardMark, byte slot, int pairRange, String guardName) {
        this.structure = structure;
        this.lootTable = lootTable;
        this.guardMark = guardMark;
        this.slot = slot;
        this.pairRange = pairRange;
        this.guardName = guardName;
    }

    /** Structure registry key, e.g. {@code violetarchive:library}. */
    public String structure() {
        return structure;
    }

    /** Loot table of the sealed chest. */
    public String lootTable() {
        return lootTable;
    }

    /** Guard PDC mark ({@code watcher} or {@code sentry}). */
    public NamespacedKey guardMark() {
        return guardMark;
    }

    /** Value of the template {@code seal_slot} / {@code guard_slot} marker. */
    public byte slot() {
        return slot;
    }

    /** How far apart chest and guard may be when they are paired by proximity. */
    public int pairRange() {
        return pairRange;
    }

    public String guardName() {
        return guardName;
    }

    public static ArchiveKind byStructure(String key) {
        for (ArchiveKind kind : values()) {
            if (kind.structure.equals(key)) {
                return kind;
            }
        }
        return null;
    }

    public static ArchiveKind byLootTable(String key) {
        for (ArchiveKind kind : values()) {
            if (kind.lootTable.equals(key)) {
                return kind;
            }
        }
        return null;
    }

    public static ArchiveKind bySlot(byte slot) {
        for (ArchiveKind kind : values()) {
            if (kind.slot == slot) {
                return kind;
            }
        }
        return null;
    }
}
