package violetarchive.bound;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import org.bukkit.inventory.ItemStack;
import violetarchive.VioletArchivePlugin;
import violetarchive.core.ArchiveModule;

/**
 * The Bound: servants the archivists bound to their buildings. Dresses any
 * mob carrying {@code violetarchive:enemy} = "custodian" (Zombie) or
 * "scribe" (Evoker) into an Archive Custodian or Archive Scribe; Scribes
 * summon Pages. Config: {@code bound} in config.yml.
 *
 * <p>Cross-module API: {@link #aegis()} builds the Custodian's Aegis. Every
 * live Bound and Page is registered in {@link violetarchive.combat.StaggerHub};
 * a Watcher's Blade parry of an Ink Bolt sends the bolt back.
 */
public final class BoundModule implements ArchiveModule {
    private VioletArchivePlugin plugin;
    private BoundService service;

    @Override
    public String id() {
        return "bound";
    }

    @Override
    public void enable(VioletArchivePlugin plugin) {
        this.plugin = plugin;
        BoundTuning tuning = BoundTuning.from(plugin.settings().section("bound"));
        service = new BoundService(plugin, tuning);
        var events = plugin.getServer().getPluginManager();
        events.registerEvents(service, plugin);
        events.registerEvents(new BoundCombat(service), plugin);
        events.registerEvents(new AegisListener(tuning), plugin);
        service.start();
    }

    @Override
    public void disable() {
        BoundSelfTest.abort(this);
        if (service != null) {
            service.shutdown();
        }
    }

    @Override
    public void debug(LiteralArgumentBuilder<CommandSourceStack> node) {
        BoundDebug.register(node, this);
    }

    VioletArchivePlugin plugin() {
        return plugin;
    }

    BoundService service() {
        return service;
    }

    boolean enabled() {
        return service != null;
    }

    /** A fresh Custodian's Aegis (rare drop of the Archive Custodian). */
    public static ItemStack aegis() {
        return BoundLoot.aegis();
    }
}
