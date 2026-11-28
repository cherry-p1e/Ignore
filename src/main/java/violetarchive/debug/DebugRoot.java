package violetarchive.debug;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.CommandSender;
import violetarchive.core.ArchiveModule;

/**
 * {@code /violetarchive <module> ...}: admin tools only, behind
 * {@code violetarchive.debug} (default op). Each module adds its own node.
 */
public final class DebugRoot {
    public static final String PERMISSION = "violetarchive.debug";

    private DebugRoot() {
    }

    public static void register(Commands registrar, List<ArchiveModule> modules) {
        LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal("violetarchive")
                .requires(source -> source.getSender().hasPermission(PERMISSION))
                .executes(ctx -> {
                    StringBuilder names = new StringBuilder();
                    for (ArchiveModule module : modules) {
                        names.append(names.isEmpty() ? "" : ", ").append(module.id());
                    }
                    say(ctx.getSource().getSender(), "modules: " + names);
                    return 1;
                });
        for (ArchiveModule module : modules) {
            LiteralArgumentBuilder<CommandSourceStack> node = Commands.literal(module.id());
            module.debug(node);
            root.then(node);
        }
        registrar.register(root.build(), "Violet Archive admin tools", List.of("varchive"));
    }

    /** Admin reply in chat (allowed: it answers the admin's own command). */
    public static void say(CommandSender sender, String text) {
        sender.sendMessage(Component.text("[violetarchive] ", NamedTextColor.DARK_PURPLE)
                .append(Component.text(text, NamedTextColor.GRAY)));
    }
}
