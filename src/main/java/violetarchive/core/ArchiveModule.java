package violetarchive.core;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import violetarchive.VioletArchivePlugin;

/**
 * One self-contained feature area. The plugin creates every module in its
 * constructor, adds each module's debug node under {@code /violetarchive},
 * then calls {@link #enable} in {@code onEnable} and {@link #disable} in
 * {@code onDisable} (reverse order).
 *
 * <p>Modules talk to each other only through persistent data (see
 * {@link violetarchive.Keys}) and the small static APIs documented on the
 * module classes, never by reaching into each other's listeners.
 */
public interface ArchiveModule {
    /** Short lowercase id; also the config section and the debug literal. */
    String id();

    /** Register listeners and timers. Called once from {@code onEnable}. */
    void enable(VioletArchivePlugin plugin);

    /** Undo everything: restore lifted blocks, remove transient entities, cancel tasks. */
    default void disable() {
    }

    /**
     * Admin-only debug node, already named {@link #id()}. Add children to it.
     * Replies go to the sender's chat (admins only). The root node already
     * requires {@code violetarchive.debug}.
     */
    default void debug(LiteralArgumentBuilder<CommandSourceStack> node) {
    }
}
