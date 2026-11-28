package violetarchive.structure;

import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.bukkit.DyeColor;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Shulker;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import violetarchive.Keys;

/**
 * Turns a template shulker into an archive guard: guard mark
 * ({@code watcher}/{@code sentry}), the shared {@code lock_id}, the home block,
 * purple shell, configured health, a name, and persistence.
 *
 * <p>Only the passed entity is touched, so this is safe inside the
 * world-generation entity transformer (the entity is not in a world yet).
 */
public final class GuardArming {
    private GuardArming() {
    }

    /** The guard kind this shulker is marked with, or null. */
    public static ArchiveKind armedKind(Shulker shulker) {
        PersistentDataContainer data = shulker.getPersistentDataContainer();
        for (ArchiveKind kind : ArchiveKind.values()) {
            if (data.has(kind.guardMark(), PersistentDataType.BYTE)) {
                return kind;
            }
        }
        return null;
    }

    /** The kind the template marker asks for, or null on an unmarked shulker. */
    public static ArchiveKind templateKind(Shulker shulker) {
        Byte slot = shulker.getPersistentDataContainer().get(StructureKeys.GUARD_SLOT, PersistentDataType.BYTE);
        return slot == null ? null : ArchiveKind.bySlot(slot);
    }

    public static UUID lockId(Shulker shulker) {
        return Seals.parse(shulker.getPersistentDataContainer().get(Keys.LOCK_ID, PersistentDataType.STRING));
    }

    /** Home block {@code [x, y, z]} or null. */
    public static int[] home(Shulker shulker) {
        int[] home = shulker.getPersistentDataContainer().get(StructureKeys.HOME, PersistentDataType.INTEGER_ARRAY);
        return home != null && home.length == 3 ? home : null;
    }

    /**
     * Arms the guard. {@code home} is the block the guard sits in; pass null to
     * use its current block.
     */
    public static void arm(Shulker guard, ArchiveKind kind, UUID lockId, int[] home, StructureConfig config) {
        PersistentDataContainer data = guard.getPersistentDataContainer();
        data.set(kind.guardMark(), PersistentDataType.BYTE, (byte) 1);
        data.set(Keys.LOCK_ID, PersistentDataType.STRING, lockId.toString());
        data.remove(StructureKeys.GUARD_SLOT);
        int[] spot = home != null ? home : new int[] {
                guard.getLocation().getBlockX(), guard.getLocation().getBlockY(), guard.getLocation().getBlockZ()};
        data.set(StructureKeys.HOME, PersistentDataType.INTEGER_ARRAY, spot);
        guard.setColor(DyeColor.PURPLE);
        guard.setPersistent(true);
        guard.setRemoveWhenFarAway(false);
        guard.customName(Component.text(kind.guardName()));
        double health = kind == ArchiveKind.LIBRARY ? config.watcherHealth() : config.sentryHealth();
        AttributeInstance max = guard.getAttribute(Attribute.MAX_HEALTH);
        if (max != null) {
            max.setBaseValue(health);
        }
        guard.setHealth(Math.min(health, max == null ? health : max.getValue()));
    }
}
