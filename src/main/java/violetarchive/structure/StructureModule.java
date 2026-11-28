package violetarchive.structure;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import violetarchive.VioletArchivePlugin;
import violetarchive.core.ArchiveModule;

/**
 * Generated archives (library and tower): arming during generation, seals on
 * the guarded chests, indestructible singing keys, and plugin-side loot.
 *
 * <p>Contract for other modules: a guard shulker carries {@code watcher} or
 * {@code sentry} (BYTE), {@code lock_id} (STRING) and {@code home}
 * (INTEGER_ARRAY x,y,z, see {@link StructureKeys#HOME}); its chest carries the
 * same {@code lock_id} plus the vanilla lock component.
 */
public final class StructureModule implements ArchiveModule {
    private final SealRegistry registry = new SealRegistry();
    private VioletArchivePlugin plugin;
    private StructureConfig config = StructureConfig.defaults();
    private SealListener seals;
    private KeyKeeper keys;
    private ArchiveRepair repair;
    private GenerationArming arming;
    private final StructureDebug debug = new StructureDebug(this);

    @Override
    public String id() {
        return "structure";
    }

    @Override
    public void enable(VioletArchivePlugin plugin) {
        this.plugin = plugin;
        this.config = StructureConfig.read(plugin.settings().section("structure"));
        seals = new SealListener(registry);
        keys = new KeyKeeper(plugin, registry, this::config);
        repair = new ArchiveRepair(registry, this::config, plugin.getLogger());
        arming = new GenerationArming(this::config);
        var events = plugin.getServer().getPluginManager();
        events.registerEvents(arming, plugin);
        events.registerEvents(repair, plugin);
        events.registerEvents(seals, plugin);
        events.registerEvents(keys, plugin);
        events.registerEvents(new ArchiveLoot(this::config, plugin.getLogger()), plugin);

        // Chunks that loaded before the plugin enabled.
        for (World world : Bukkit.getWorlds()) {
            for (Chunk chunk : world.getLoadedChunks()) {
                for (SealRegistry.Spot spot : registry.scan(chunk)) {
                    if (spot.lockId() == null) {
                        repair.pairChest(spot);
                    }
                }
            }
            for (Entity entity : world.getEntities()) {
                if (entity instanceof Item item) {
                    keys.protect(item);
                }
            }
        }
        var scheduler = Bukkit.getScheduler();
        scheduler.runTaskTimer(plugin, () -> seals.glow(config.sealGlowRange()), 20L, 20L);
        scheduler.runTaskTimer(plugin, keys::watch, 10L, 10L);
        scheduler.runTaskTimer(plugin, keys::sing, config.songInterval(), config.songInterval());
    }

    @Override
    public void disable() {
        debug.abort();
    }

    @Override
    public void debug(LiteralArgumentBuilder<CommandSourceStack> node) {
        debug.build(node);
    }

    StructureConfig config() {
        return config;
    }

    VioletArchivePlugin plugin() {
        return plugin;
    }

    SealRegistry registry() {
        return registry;
    }

    SealListener seals() {
        return seals;
    }

    KeyKeeper keys() {
        return keys;
    }

    GenerationArming arming() {
        return arming;
    }

    ArchiveRepair repair() {
        return repair;
    }
}
