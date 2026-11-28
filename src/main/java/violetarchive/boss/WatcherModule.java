package violetarchive.boss;

import com.destroystokyo.paper.entity.ai.VanillaGoal;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Shulker;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;
import violetarchive.Keys;
import violetarchive.VioletArchivePlugin;
import violetarchive.combat.StaggerHub;
import violetarchive.core.ArchiveModule;

/**
 * The Purpur Watcher boss (enemy card in docs/DESIGN.md). The structure
 * module marks a library shulker with {@code violetarchive:watcher} and sets
 * its health and drops; this module gives it a brain.
 *
 * <p>Every loaded watcher is <em>known</em> (registered in {@link StaggerHub},
 * vanilla bullet goal removed). Only watchers with a player within the
 * activation radius are <em>active</em> and ticked by the one shared timer;
 * the others cost nothing.
 */
public final class WatcherModule implements ArchiveModule {
    private final Map<UUID, Encounter> known = new HashMap<>();
    private final Set<Encounter> active = new LinkedHashSet<>();
    private VioletArchivePlugin plugin;
    private WatcherConfig config;
    private Liftables liftables;
    private BukkitTask ticker;
    private BukkitTask scanner;
    private final WatcherDebug debug = new WatcherDebug(this);

    @Override
    public String id() {
        return "watcher";
    }

    @Override
    public void enable(VioletArchivePlugin plugin) {
        this.plugin = plugin;
        this.config = WatcherConfig.load(plugin.settings().section("watcher"),
                plugin.getConfig().getStringList("watcher.liftable"), plugin.getLogger());
        this.liftables = new Liftables(config.liftable());
        plugin.getServer().getPluginManager().registerEvents(new WatcherListener(this), plugin);
        for (World world : Bukkit.getWorlds()) {
            for (Chunk chunk : world.getLoadedChunks()) {
                BlockJournal.restoreChunk(chunk, plugin.getLogger());
            }
            for (Shulker shulker : world.getEntitiesByClass(Shulker.class)) {
                if (isWatcher(shulker)) {
                    register(shulker);
                }
            }
        }
        ticker = Bukkit.getScheduler().runTaskTimer(plugin, this::tickActive, 1L, 1L);
        scanner = Bukkit.getScheduler().runTaskTimer(plugin, this::scan, 20L, 20L);
    }

    @Override
    public void disable() {
        for (Encounter e : new ArrayList<>(known.values())) {
            try {
                e.cleanup();
            } catch (RuntimeException exception) {
                plugin.getLogger().warning("Watcher cleanup failed: " + exception);
            }
        }
        known.clear();
        active.clear();
        debug.shutdown();
        if (ticker != null) {
            ticker.cancel();
        }
        if (scanner != null) {
            scanner.cancel();
        }
    }

    @Override
    public void debug(LiteralArgumentBuilder<CommandSourceStack> node) {
        debug.build(node);
    }

    // ----------------------------------------------------------------- registry

    VioletArchivePlugin plugin() {
        return plugin;
    }

    WatcherConfig config() {
        return config;
    }

    Liftables liftables() {
        return liftables;
    }

    Collection<Encounter> known() {
        return known.values();
    }

    static boolean isWatcher(Entity entity) {
        return entity instanceof Shulker
                && entity.getPersistentDataContainer().has(Keys.WATCHER, PersistentDataType.BYTE);
    }

    Encounter encounter(Entity entity) {
        return entity == null ? null : known.get(entity.getUniqueId());
    }

    /** Makes a loaded watcher known: brain created (dormant), bullet goal removed, hub registered. */
    Encounter register(Shulker shulker) {
        Encounter existing = known.get(shulker.getUniqueId());
        if (existing != null && existing.watcher() == shulker) {
            return existing;
        }
        if (existing != null) {
            forget(existing, false);
        }
        var goals = Bukkit.getMobGoals();
        goals.removeGoal(shulker, VanillaGoal.SHULKER_ATTACK);
        goals.removeGoal(shulker, VanillaGoal.SHULKER_PEEK);
        shulker.setPeek(0);
        Encounter encounter = new Encounter(this, shulker, config);
        known.put(shulker.getUniqueId(), encounter);
        StaggerHub.register(shulker, (by, amount) -> encounter.poiseHit(by, amount));
        return encounter;
    }

    /** Drops a watcher: death plays its burst, anything else just cleans up. */
    void forget(Encounter encounter, boolean died) {
        if (died) {
            encounter.die();
        } else {
            encounter.cleanup();
        }
        known.remove(encounter.watcher().getUniqueId(), encounter);
        active.remove(encounter);
    }

    void markActive(Encounter encounter) {
        active.add(encounter);
    }

    void markInactive(Encounter encounter) {
        active.remove(encounter);
    }

    Collection<Encounter> activeEncounters() {
        return active;
    }

    /** Nearest known watcher to a point (same world), or null. */
    Encounter nearest(Location at) {
        Encounter best = null;
        double bestD = Double.MAX_VALUE;
        for (Encounter e : known.values()) {
            if (!e.watcher().isValid() || !e.watcher().getWorld().equals(at.getWorld())) {
                continue;
            }
            double d = e.watcher().getLocation().distanceSquared(at);
            if (d < bestD) {
                bestD = d;
                best = e;
            }
        }
        return best;
    }

    /** True if some live watcher currently holds the block that belongs in this hole. */
    boolean held(org.bukkit.block.Block hole) {
        for (Encounter e : known.values()) {
            for (LiftedBlock lb : e.lifted()) {
                if (!lb.finished() && lb.hole().equals(hole)) {
                    return true;
                }
            }
        }
        return false;
    }

    void later(long ticks, Runnable task) {
        if (plugin.isEnabled()) {
            Bukkit.getScheduler().runTaskLater(plugin, task, ticks);
        } else {
            task.run();
        }
    }

    // ----------------------------------------------------------------- timers

    private void tickActive() {
        if (active.isEmpty()) {
            return;
        }
        for (Encounter e : List.copyOf(active)) {
            try {
                e.tick();
            } catch (RuntimeException exception) {
                plugin.getLogger().warning("Watcher tick failed, resetting it: " + exception);
                exception.printStackTrace();
                try {
                    e.deactivate();
                } catch (RuntimeException ignored) {
                    active.remove(e);
                }
            }
        }
    }

    /** Lazy wake-up: any watcher within the activation radius of a player becomes active. */
    private void scan() {
        known.values().removeIf(e -> {
            if (e.watcher().isValid()) {
                return false;
            }
            e.cleanup();
            active.remove(e);
            return true;
        });
        for (Player player : Bukkit.getOnlinePlayers()) {
            for (Shulker shulker : player.getLocation().getNearbyEntitiesByType(Shulker.class, config.activationRadius())) {
                if (!isWatcher(shulker) || shulker.isDead()) {
                    continue;
                }
                Encounter e = register(shulker);
                if (!e.active()) {
                    e.activate();
                }
            }
        }
    }
}
