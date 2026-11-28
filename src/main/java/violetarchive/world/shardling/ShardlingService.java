package violetarchive.world.shardling;

import com.destroystokyo.paper.entity.ai.GoalType;
import com.destroystokyo.paper.entity.ai.MobGoals;
import com.destroystokyo.paper.event.entity.EntityRemoveFromWorldEvent;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Directional;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Endermite;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;
import violetarchive.combat.Poise;
import violetarchive.combat.StaggerHub;
import violetarchive.combat.TokenCoordinator;
import violetarchive.core.Transients;
import violetarchive.fx.Signals;
import violetarchive.item.ArchiveItems;
import violetarchive.world.WorldKeys;

/**
 * Owns every live Shardling: waking the grove, spawning, the axe-shatter
 * weakness, poise, loot, and cleanup on death, unload and disable.
 * Shardlings are never saved to disk; a leash also removes them once no
 * player has been near for a while.
 */
public final class ShardlingService implements Listener {
    private static final Set<Material> CRYSTALS = Set.of(
            Material.AMETHYST_CLUSTER, Material.LARGE_AMETHYST_BUD,
            Material.MEDIUM_AMETHYST_BUD, Material.SMALL_AMETHYST_BUD);
    private static final int MAX_HUM_POINTS = 12;

    private final Plugin plugin;
    private final ShardlingTuning tuning;
    private final TokenCoordinator tokens;
    private final Map<UUID, Shardling> live = new HashMap<>();
    private final Map<UUID, Long> wakeReady = new HashMap<>();
    private final Set<BukkitTask> wakes = new HashSet<>();
    private BukkitTask leash;

    public ShardlingService(Plugin plugin, ShardlingTuning tuning) {
        this.plugin = plugin;
        this.tuning = tuning;
        this.tokens = new TokenCoordinator(tuning.maxLunging(), tuning.telegraphGapTicks(), TokenCoordinator.SHARED_MELEE);
    }

    public void start() {
        leash = Bukkit.getScheduler().runTaskTimer(plugin, this::leashTick, 20L, 20L);
    }

    public ShardlingTuning tuning() {
        return tuning;
    }

    public TokenCoordinator tokens() {
        return tokens;
    }

    public Collection<Shardling> live() {
        return Collections.unmodifiableCollection(live.values());
    }

    public Shardling get(Entity entity) {
        return entity == null ? null : live.get(entity.getUniqueId());
    }

    public static boolean isShardling(Entity entity) {
        return entity instanceof Endermite
                && entity.getPersistentDataContainer().has(WorldKeys.SHARDLING, PersistentDataType.BYTE);
    }

    // ---- waking the grove ----

    /**
     * Rolls the wake chance for a player who broke a crystal in the forest,
     * respecting the per-player cooldown. Returns true if the grove wakes.
     */
    public boolean maybeWake(Block broken, Player player) {
        long now = Bukkit.getCurrentTick();
        Long ready = wakeReady.get(player.getUniqueId());
        if (ready != null && now < ready) {
            return false;
        }
        if (ThreadLocalRandom.current().nextDouble() >= tuning.wakeChance()) {
            return false;
        }
        wakeReady.put(player.getUniqueId(), now + tuning.wakeCooldownTicks());
        wake(broken, player);
        return true;
    }

    /**
     * The ambush with a tell: nearby crystals hum with purple dust for
     * {@code humTicks}, then 2-4 Shardlings climb out of crystal positions.
     */
    public void wake(Block origin, Player target) {
        List<Block> crystals = crystalsAround(origin, tuning.wakeRadius());
        Collections.shuffle(crystals);
        List<Block> hum = crystals.subList(0, Math.min(MAX_HUM_POINTS, crystals.size()));
        World world = origin.getWorld();
        Location center = origin.getLocation().add(0.5, 0.5, 0.5);
        world.playSound(center, Sound.BLOCK_AMETHYST_BLOCK_RESONATE, SoundCategory.HOSTILE, 1.2f, 0.7f);
        int[] elapsed = {0};
        BukkitTask[] task = new BukkitTask[1];
        task[0] = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            elapsed[0] += 4;
            if (!world.isChunkLoaded(origin.getX() >> 4, origin.getZ() >> 4)) {
                stopWake(task[0]);
                return;
            }
            for (int i = 0; i < hum.size(); i++) {
                Location at = hum.get(i).getLocation().add(0.5, 0.5, 0.5);
                Signals.arcane(at, 3);
                if (i < 4) {
                    float pitch = 0.6f + 0.8f * Math.min(1f, elapsed[0] / (float) tuning.humTicks());
                    world.playSound(at, Sound.BLOCK_AMETHYST_BLOCK_RESONATE, SoundCategory.HOSTILE, 0.7f, pitch);
                }
            }
            if (elapsed[0] >= tuning.humTicks()) {
                stopWake(task[0]);
                emerge(origin, hum, target);
            }
        }, 4L, 4L);
        wakes.add(task[0]);
    }

    private void stopWake(BukkitTask task) {
        if (task != null) {
            task.cancel();
            wakes.remove(task);
        }
    }

    private void emerge(Block origin, List<Block> crystals, Player target) {
        int count = tuning.minCount()
                + ThreadLocalRandom.current().nextInt(tuning.maxCount() - tuning.minCount() + 1);
        for (int i = 0; i < count; i++) {
            Location at = crystals.isEmpty()
                    ? origin.getLocation().add(0.5, 0.1, 0.5)
                    : emergeSpot(crystals.get(i % crystals.size()), origin);
            Shardling s = spawn(at, target != null && target.isValid() ? target : null);
            if (s != null) {
                Signals.arcane(at.clone().add(0, 0.3, 0), 6);
                at.getWorld().playSound(at, Sound.BLOCK_AMETHYST_CLUSTER_BREAK, SoundCategory.HOSTILE, 0.9f, 1.3f);
            }
        }
    }

    private static Location emergeSpot(Block crystal, Block fallback) {
        BlockFace face = crystal.getBlockData() instanceof Directional d ? d.getFacing() : BlockFace.UP;
        Block out = crystal.getRelative(face);
        if (out.isPassable() && out.getRelative(BlockFace.UP).isPassable()) {
            return out.getLocation().add(0.5, face == BlockFace.DOWN ? 0 : 0.05, 0.5);
        }
        return fallback.getLocation().add(0.5, 0.1, 0.5);
    }

    static List<Block> crystalsAround(Block origin, int radius) {
        List<Block> found = new ArrayList<>();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dy = -radius; dy <= radius; dy++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (dx * dx + dy * dy + dz * dz > radius * radius) {
                        continue;
                    }
                    Block b = origin.getRelative(dx, dy, dz);
                    if (CRYSTALS.contains(b.getType())) {
                        found.add(b);
                    }
                }
            }
        }
        return found;
    }

    // ---- spawning ----

    /** Spawns one Shardling with its crystal passenger. Null if the spawn was refused (peaceful, another plugin). */
    public Shardling spawn(Location at, Player target) {
        World world = at.getWorld();
        Endermite mite = world.spawn(at, Endermite.class, m -> {
            m.getPersistentDataContainer().set(WorldKeys.SHARDLING, PersistentDataType.BYTE, (byte) 1);
            m.setPersistent(false);
            m.setRemoveWhenFarAway(true);
            m.setPlayerSpawned(false);
            m.setLifetimeTicks(0);
            m.customName(Component.translatable("entity.violetarchive.shardling", "Shardling"));
            m.setCustomNameVisible(false);
            AttributeInstance max = m.getAttribute(Attribute.MAX_HEALTH);
            if (max != null) {
                max.setBaseValue(tuning.health());
            }
            m.setHealth(tuning.health());
        });
        if (!mite.isValid()) {
            return null;
        }
        BlockDisplay shard = world.spawn(at, BlockDisplay.class, d -> {
            d.setBlock(Material.AMETHYST_CLUSTER.createBlockData());
            d.setTransformation(Shardling.restPose());
            Transients.tag(d);
        });
        mite.addPassenger(shard);
        Shardling brain = new Shardling(mite, shard, tuning, tokens);
        MobGoals goals = Bukkit.getMobGoals();
        goals.removeAllGoals(mite, GoalType.MOVE);
        goals.removeAllGoals(mite, GoalType.LOOK);
        // Purpur's "has_rider" goal survives removal; it only runs while a player rides the mob.
        goals.addGoal(mite, 1, brain);
        live.put(mite.getUniqueId(), brain);
        StaggerHub.register(mite, (by, amount) -> {
            if (amount.isInfinite() || brain.poise().damage(amount)) {
                brain.stagger();
            }
        });
        if (target != null) {
            mite.setTarget(target);
        }
        return brain;
    }

    // ---- combat events ----

    /** Axes shatter a Shardling in one hit: the visible weakness. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onAxe(EntityDamageByEntityEvent event) {
        if (!isShardling(event.getEntity()) || !(event.getDamager() instanceof Player player)) {
            return;
        }
        if (!Tag.ITEMS_AXES.isTagged(player.getInventory().getItemInMainHand().getType())) {
            return;
        }
        Endermite mite = (Endermite) event.getEntity();
        event.setDamage(mite.getHealth() + 100);
        shatterFx(mite.getLocation());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent event) {
        Shardling s = get(event.getEntity());
        if (s == null || s.mite().getHealth() - event.getFinalDamage() <= 0) {
            return;
        }
        if (s.poise().damage(Poise.poiseDamageFor(event.getDamager()))) {
            s.stagger();
        }
    }

    @EventHandler
    public void onDeath(EntityDeathEvent event) {
        if (!isShardling(event.getEntity())) {
            return;
        }
        event.getDrops().clear();
        if (ThreadLocalRandom.current().nextDouble() < tuning.shardDropChance()) {
            event.getDrops().add(ArchiveItems.resonantShard(1));
        }
        Location at = event.getEntity().getLocation();
        at.getWorld().spawnParticle(Particle.BLOCK, at.clone().add(0, 0.3, 0), 12, 0.2, 0.2, 0.2, 0.1,
                Material.AMETHYST_CLUSTER.createBlockData());
        forget(event.getEntity());
    }

    /** Catch-all: despawn, unload, /kill, plugin removal. */
    @EventHandler
    public void onRemove(EntityRemoveFromWorldEvent event) {
        if (live.containsKey(event.getEntity().getUniqueId())) {
            forget(event.getEntity());
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onRetarget(EntityTargetEvent event) {
        Shardling s = get(event.getEntity());
        if (s != null && s.tokenTarget() != null
                && (event.getTarget() == null || !s.tokenTarget().equals(event.getTarget().getUniqueId()))
                && s.state() == Shardling.State.CHASE) {
            tokens.release(s.mite().getUniqueId());
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        tokens.forgetTarget(event.getPlayer().getUniqueId());
        wakeReady.remove(event.getPlayer().getUniqueId());
    }

    /** Shardlings are never saved; anything tagged that loads from disk is stale. */
    @EventHandler
    public void onLoad(EntitiesLoadEvent event) {
        for (Entity entity : event.getEntities()) {
            if (isShardling(entity)) {
                entity.remove();
            }
        }
    }

    // ---- lifecycle ----

    /** Instant death with the crystal-break sound (used by the axe and by debug). */
    public void shatter(Shardling s, Player by) {
        shatterFx(s.mite().getLocation());
        if (by != null) {
            s.mite().damage(s.mite().getHealth() + 100, by);
        } else {
            s.mite().setHealth(0);
        }
    }

    private static void shatterFx(Location at) {
        World w = at.getWorld();
        w.playSound(at, Sound.BLOCK_AMETHYST_CLUSTER_BREAK, SoundCategory.HOSTILE, 1.2f, 0.9f);
        w.playSound(at, Sound.BLOCK_GLASS_BREAK, SoundCategory.HOSTILE, 0.6f, 1.4f);
        w.spawnParticle(Particle.BLOCK, at.clone().add(0, 0.3, 0), 30, 0.3, 0.3, 0.3, 0.2,
                Material.AMETHYST_CLUSTER.createBlockData());
    }

    private void forget(Entity mite) {
        Shardling s = live.remove(mite.getUniqueId());
        StaggerHub.unregister(mite);
        tokens.release(mite.getUniqueId());
        if (s != null) {
            s.forget();
            Transients.remove(s.shard());
        }
        for (Entity passenger : mite.getPassengers()) {
            if (Transients.isTransient(passenger)) {
                Transients.remove(passenger);
            }
        }
    }

    /** Remove one Shardling quietly (leash, debug cleanup). */
    public void despawn(Shardling s) {
        Location at = s.mite().getLocation();
        Signals.arcane(at.clone().add(0, 0.3, 0), 6);
        forget(s.mite());
        s.mite().remove();
    }

    private void leashTick() {
        long now = Bukkit.getCurrentTick();
        double r = tuning.leashRadius();
        for (Shardling s : new ArrayList<>(live.values())) {
            Endermite mite = s.mite();
            if (!mite.isValid()) {
                forget(mite);
                continue;
            }
            if (mite.getLocation().getNearbyPlayers(r).stream().anyMatch(p -> !p.isDead()
                    && (p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE))) {
                s.lastPlayerNear = now;
            } else if (now - s.lastPlayerNear > tuning.leashTicks()) {
                despawn(s);
            }
        }
    }

    public void shutdown() {
        if (leash != null) {
            leash.cancel();
        }
        for (BukkitTask task : wakes) {
            task.cancel();
        }
        wakes.clear();
        for (Shardling s : new ArrayList<>(live.values())) {
            forget(s.mite());
            s.mite().remove();
        }
        live.clear();
        tokens.clear();
    }
}
