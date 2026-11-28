package violetarchive.structure;

import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;
import org.bukkit.Bukkit;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Shulker;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import violetarchive.item.ArchiveItems;

/**
 * Archive Keys can never be lost.
 *
 * <ul>
 *   <li>A guard's death drops its key (plus Resonant Shards).</li>
 *   <li>A key lying on the ground is invulnerable, immune to fire, lava,
 *       cactus, explosions and lightning, and never despawns.</li>
 *   <li>A key that falls below the world, or is destroyed anyway, comes back
 *       on top of its chest (or, if the chest is unknown, where its guard
 *       died, raised to the surface) with a purple teleport flash.</li>
 *   <li>While a player holds a key, it chimes every few seconds within range
 *       of its seal, higher the closer they are ({@link KeySong}).</li>
 * </ul>
 */
public final class KeyKeeper implements Listener {
    private static final Set<EntityRemoveEvent.Cause> LOST = Set.of(
            EntityRemoveEvent.Cause.DEATH,
            EntityRemoveEvent.Cause.DESPAWN,
            EntityRemoveEvent.Cause.OUT_OF_WORLD,
            EntityRemoveEvent.Cause.DISCARD,
            EntityRemoveEvent.Cause.EXPLODE,
            EntityRemoveEvent.Cause.HIT);

    private final Plugin plugin;
    private final SealRegistry registry;
    private final Supplier<StructureConfig> config;
    private final Set<Item> tracked = new HashSet<>();

    public KeyKeeper(Plugin plugin, SealRegistry registry, Supplier<StructureConfig> config) {
        this.plugin = plugin;
        this.registry = registry;
        this.config = config;
    }

    // --- guard death ---------------------------------------------------------

    @EventHandler
    public void onDeath(EntityDeathEvent event) {
        LivingEntity entity = event.getEntity();
        if (!(entity instanceof Shulker shulker)) {
            return;
        }
        ArchiveKind kind = GuardArming.armedKind(shulker);
        UUID lockId = GuardArming.lockId(shulker);
        if (kind == null || lockId == null) {
            return;
        }
        event.getDrops().add(ArchiveItems.key(lockId));
        int shards = shardCount(kind, config.get(), ThreadLocalRandom.current().nextInt(1000));
        if (shards > 0) {
            event.getDrops().add(ArchiveItems.resonantShard(shards));
        }
        Location at = entity.getLocation();
        registry.rememberDeath(entity.getWorld(), lockId, at.getBlockX(), at.getBlockY(), at.getBlockZ());
    }

    /** Resonant Shards a guard drops; {@code roll} is any non-negative int. */
    public static int shardCount(ArchiveKind kind, StructureConfig config, int roll) {
        if (kind == ArchiveKind.TOWER) {
            return config.sentryShards();
        }
        int span = config.watcherShardsMax() - config.watcherShardsMin() + 1;
        return config.watcherShardsMin() + Math.floorMod(roll, Math.max(1, span));
    }

    // --- dropped keys --------------------------------------------------------

    @EventHandler(ignoreCancelled = true, priority = EventPriority.MONITOR)
    public void onItemSpawn(ItemSpawnEvent event) {
        protect(event.getEntity());
    }

    @EventHandler
    public void onEntitiesLoad(EntitiesLoadEvent event) {
        for (Entity entity : event.getEntities()) {
            if (entity instanceof Item item) {
                protect(item);
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Item item && ArchiveItems.isKey(item.getItemStack())
                && event.getCause() != EntityDamageEvent.DamageCause.VOID) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onRemove(EntityRemoveEvent event) {
        if (!(event.getEntity() instanceof Item item)) {
            return;
        }
        tracked.remove(item);
        if (!lost(event.getCause()) || !ArchiveItems.isKey(item.getItemStack())) {
            return;
        }
        ItemStack stack = item.getItemStack().clone();
        World world = item.getWorld();
        // Spawning during a removal is unsafe; do it on the next tick.
        Bukkit.getScheduler().runTask(plugin, () -> respawn(stack, world));
    }

    /** True for removals that would destroy a key (not pickups, merges, unloads or plugin removals). */
    public static boolean lost(EntityRemoveEvent.Cause cause) {
        return LOST.contains(cause);
    }

    /** Drops a fresh copy of a destroyed key at its home. Returns the new item. */
    public Item respawn(ItemStack stack, World world) {
        Location home = home(ArchiveItems.lockId(stack), world);
        home.getWorld().getChunkAt(home.getBlockX() >> 4, home.getBlockZ() >> 4);
        Item copy = home.getWorld().dropItem(home, stack);
        copy.setVelocity(new org.bukkit.util.Vector());
        protect(copy);
        SealFx.keyReturns(home);
        return copy;
    }

    /** Makes a dropped key indestructible and tracks it. Returns false for other items. */
    public boolean protect(Item item) {
        if (!ArchiveItems.isKey(item.getItemStack())) {
            return false;
        }
        item.setInvulnerable(true);
        item.setUnlimitedLifetime(true);
        item.setImmuneToFire(true);
        item.setImmuneToCactus(true);
        item.setImmuneToExplosion(true);
        item.setImmuneToLightning(true);
        item.setPersistent(true);
        tracked.add(item);
        return true;
    }

    /** Every 10 ticks: keys that fell below the world go home. */
    public void watch() {
        Iterator<Item> it = tracked.iterator();
        while (it.hasNext()) {
            Item item = it.next();
            if (!item.isValid()) {
                it.remove();
                continue;
            }
            if (item.getLocation().getY() < item.getWorld().getMinHeight()) {
                returnHome(item);
            }
        }
    }

    /** Sends a key item back to its seal. Returns where it went. */
    public Location returnHome(Item item) {
        Location home = home(ArchiveItems.lockId(item.getItemStack()), item.getWorld());
        home.getWorld().getChunkAt(home.getBlockX() >> 4, home.getBlockZ() >> 4);
        item.setVelocity(new org.bukkit.util.Vector());
        item.setFallDistance(0);
        item.teleport(home);
        item.setVelocity(new org.bukkit.util.Vector());
        SealFx.keyReturns(home);
        return home;
    }

    /** Top of the key's chest; else its guard's death spot raised to the surface; else world spawn. */
    public Location home(UUID lockId, World preferred) {
        if (lockId != null) {
            Location chest = registry.chestAnywhere(lockId, preferred);
            if (chest != null) {
                return chest.add(0.5, 1.2, 0.5);
            }
            Location death = registry.death(lockId, preferred);
            if (death != null) {
                Location safe = surface(death);
                if (safe != null) {
                    return safe;
                }
            }
        }
        World world = preferred != null ? preferred : Bukkit.getWorlds().getFirst();
        Location spawn = world.getSpawnLocation().add(0.5, 0.5, 0.5);
        Location safe = surface(spawn);
        return safe != null ? safe : spawn;
    }

    private static Location surface(Location at) {
        World world = at.getWorld();
        int y = world.getHighestBlockYAt(at.getBlockX(), at.getBlockZ(), HeightMap.MOTION_BLOCKING_NO_LEAVES);
        if (y <= world.getMinHeight() || world.getBlockAt(at.getBlockX(), y, at.getBlockZ()).getType().isAir()) {
            return null;
        }
        return new Location(world, at.getBlockX() + 0.5, y + 1.2, at.getBlockZ() + 0.5);
    }

    public int trackedCount() {
        return tracked.size();
    }

    // --- the song ------------------------------------------------------------

    /** Every {@code key-song-interval} ticks: each key holder hears its seal. */
    public void sing() {
        double range = config.get().songRange();
        for (Player player : Bukkit.getOnlinePlayers()) {
            UUID lockId = heldKey(player);
            if (lockId == null) {
                continue;
            }
            int[] chest = registry.chest(player.getWorld(), lockId);
            if (chest == null) {
                continue;
            }
            Location seal = new Location(player.getWorld(), chest[0] + 0.5, chest[1] + 0.5, chest[2] + 0.5);
            double distance = player.getLocation().distance(seal);
            float pitch = KeySong.pitch(distance, range);
            if (pitch < 0) {
                continue;
            }
            player.playSound(player.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS,
                    KeySong.volume(distance, range), pitch);
        }
    }

    private static UUID heldKey(Player player) {
        ItemStack main = player.getInventory().getItemInMainHand();
        if (ArchiveItems.isKey(main)) {
            return ArchiveItems.lockId(main);
        }
        ItemStack off = player.getInventory().getItemInOffHand();
        return ArchiveItems.isKey(off) ? ArchiveItems.lockId(off) : null;
    }
}
