package violetarchive.world.sentry;

import com.destroystokyo.paper.entity.ai.MobGoals;
import com.destroystokyo.paper.entity.ai.VanillaGoal;
import com.destroystokyo.paper.event.entity.EntityRemoveFromWorldEvent;
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Shulker;
import org.bukkit.entity.ShulkerBullet;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityTeleportEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.projectiles.ProjectileSource;
import org.bukkit.scheduler.BukkitTask;
import violetarchive.Keys;
import violetarchive.combat.Poise;
import violetarchive.combat.StaggerHub;
import violetarchive.combat.TokenCoordinator;
import violetarchive.fx.Signals;
import violetarchive.world.WorldKeys;

/**
 * Finds Archive Sentries (shulkers with {@code violetarchive:sentry}), takes
 * over their shots and runs their brains. Ordinary shulkers are never touched.
 *
 * <p>Vanilla bullets from a sentry are cancelled and replaced by the
 * telegraphed bolt. Hitting a sentry bolt (melee or projectile) sends a new
 * bullet back at its sentry; that reflected bullet costs the sentry poise
 * and forces its shell open. Teleports further than the configured radius
 * from home are cancelled.
 */
public final class SentryService implements Listener {
    private static final int SCAN_TICKS = 40;
    private static final double SCAN_RADIUS = 48;

    private final Plugin plugin;
    private final SentryTuning tuning;
    private final TokenCoordinator ranged = new TokenCoordinator(1, 10, TokenCoordinator.SHARED_RANGED);
    private final Map<UUID, SentryBrain> brains = new HashMap<>();
    private BukkitTask ticker;
    private BukkitTask scanner;
    /** True while the reflect damage is applied, so the hand item adds no extra poise. */
    private boolean reflecting;

    public SentryService(Plugin plugin, SentryTuning tuning) {
        this.plugin = plugin;
        this.tuning = tuning;
    }

    public SentryTuning tuning() {
        return tuning;
    }

    public TokenCoordinator tokens() {
        return ranged;
    }

    public void start() {
        for (World world : Bukkit.getWorlds()) {
            for (Shulker shulker : world.getEntitiesByClass(Shulker.class)) {
                if (isSentry(shulker)) {
                    install(shulker);
                }
            }
        }
        ticker = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
        scanner = Bukkit.getScheduler().runTaskTimer(plugin, this::scan, SCAN_TICKS, SCAN_TICKS);
    }

    public static boolean isSentry(Entity entity) {
        return entity instanceof Shulker
                && entity.getPersistentDataContainer().has(Keys.SENTRY, PersistentDataType.BYTE);
    }

    public Collection<SentryBrain> brains() {
        return Collections.unmodifiableCollection(brains.values());
    }

    public SentryBrain brain(Entity entity) {
        return entity == null ? null : brains.get(entity.getUniqueId());
    }

    /** Start managing a sentry. Idempotent. Stores home if the structure module did not. */
    public SentryBrain install(Shulker shulker) {
        SentryBrain existing = brains.get(shulker.getUniqueId());
        if (existing != null) {
            return existing;
        }
        var pdc = shulker.getPersistentDataContainer();
        int[] home = pdc.get(WorldKeys.HOME, PersistentDataType.INTEGER_ARRAY);
        if (home == null || home.length < 3) {
            Location at = shulker.getLocation();
            home = new int[] {at.getBlockX(), at.getBlockY(), at.getBlockZ()};
            pdc.set(WorldKeys.HOME, PersistentDataType.INTEGER_ARRAY, home);
        }
        MobGoals goals = Bukkit.getMobGoals();
        goals.removeGoal(shulker, VanillaGoal.SHULKER_ATTACK);
        goals.removeGoal(shulker, VanillaGoal.SHULKER_PEEK);
        shulker.setPeek(0f);
        long now = Bukkit.getCurrentTick();
        SentryBrain brain = new SentryBrain(shulker, home, tuning, ranged, now);
        brains.put(shulker.getUniqueId(), brain);
        StaggerHub.register(shulker, (by, amount) -> {
            long t = Bukkit.getCurrentTick();
            if (amount.isInfinite()) {
                brain.stagger(t);
            } else {
                brain.poiseHit(amount, t);
            }
        });
        return brain;
    }

    /** Stop managing a sentry now (death, unload, debug cleanup). */
    public void uninstall(Entity shulker) {
        SentryBrain brain = brains.remove(shulker.getUniqueId());
        StaggerHub.unregister(shulker);
        if (brain != null) {
            brain.forget();
        }
    }

    private void tick() {
        long now = Bukkit.getCurrentTick();
        for (SentryBrain brain : new ArrayList<>(brains.values())) {
            if (!brain.shulker().isValid()) {
                uninstall(brain.shulker());
                continue;
            }
            brain.tick(now);
        }
    }

    /** The structure module may arm a sentry after its chunk loaded: look around End players. */
    private void scan() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.getWorld().getEnvironment() != World.Environment.THE_END) {
                continue;
            }
            for (Shulker shulker : player.getLocation().getNearbyEntitiesByType(Shulker.class, SCAN_RADIUS)) {
                if (!brains.containsKey(shulker.getUniqueId()) && isSentry(shulker)) {
                    install(shulker);
                }
            }
        }
    }

    // ---- shots ----

    /** Vanilla sentry bullets never fly: cancel and ask for the telegraphed bolt instead. */
    @EventHandler(ignoreCancelled = true)
    public void onLaunch(ProjectileLaunchEvent event) {
        if (!(event.getEntity() instanceof ShulkerBullet bullet) || isOurs(bullet)) {
            return;
        }
        if (!(bullet.getShooter() instanceof Shulker shooter) || !isSentry(shooter)) {
            return;
        }
        event.setCancelled(true);
        SentryBrain brain = install(shooter);
        brain.requestShot(Bukkit.getCurrentTick());
    }

    private static boolean isOurs(ShulkerBullet bullet) {
        var pdc = bullet.getPersistentDataContainer();
        return pdc.has(WorldKeys.SENTRY_BOLT, PersistentDataType.BYTE)
                || pdc.has(WorldKeys.REFLECTED, PersistentDataType.BYTE);
    }

    private SentryBrain ownerOf(ShulkerBullet bullet) {
        if (!bullet.getPersistentDataContainer().has(WorldKeys.SENTRY_BOLT, PersistentDataType.BYTE)) {
            return null;
        }
        return bullet.getShooter() instanceof Shulker s ? brains.get(s.getUniqueId()) : null;
    }

    /** Melee on a sentry bolt: the player knocks it back. */
    @EventHandler(ignoreCancelled = true)
    public void onSwing(PrePlayerAttackEntityEvent event) {
        if (event.getAttacked() instanceof ShulkerBullet bullet && ownerOf(bullet) != null) {
            event.setCancelled(true);
            reflect(bullet, event.getPlayer());
        }
    }

    /** Fallback: any player-caused damage to a sentry bolt (arrows, sweeps) reflects it too. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBoltDamaged(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof ShulkerBullet bullet) || ownerOf(bullet) == null) {
            return;
        }
        Player by = null;
        if (event.getDamager() instanceof Player p) {
            by = p;
        } else if (event.getDamager() instanceof Projectile proj && proj.getShooter() instanceof Player p) {
            by = p;
        }
        if (by != null) {
            event.setCancelled(true);
            reflect(bullet, by);
        }
    }

    /**
     * Sends a new bullet from where {@code bullet} was back at its sentry,
     * credited to {@code by}. Returns the new bullet, or null if the bullet
     * has no live sentry. Other modules (a parry) may call this through
     * {@link violetarchive.world.WorldModule#reflect}.
     */
    public ShulkerBullet reflect(ShulkerBullet bullet, LivingEntity by) {
        if (!(bullet.getShooter() instanceof Shulker sentry) || !brains.containsKey(sentry.getUniqueId())) {
            return null;
        }
        Location at = bullet.getLocation();
        bullet.remove();
        ShulkerBullet back = at.getWorld().spawn(at, ShulkerBullet.class, b -> {
            b.getPersistentDataContainer().set(WorldKeys.REFLECTED, PersistentDataType.BYTE, (byte) 1);
            b.setShooter(by);
            b.setTarget(sentry);
        });
        at.getWorld().playSound(at, Sound.BLOCK_AMETHYST_BLOCK_HIT, SoundCategory.PLAYERS, 1.2f, 1.8f);
        at.getWorld().playSound(at, Sound.ITEM_SHIELD_BLOCK, SoundCategory.PLAYERS, 0.8f, 1.4f);
        Signals.arcane(at, 6);
        return back;
    }

    private static boolean isReflectedAt(ShulkerBullet bullet, Entity sentry) {
        if (bullet.getPersistentDataContainer().has(WorldKeys.REFLECTED, PersistentDataType.BYTE)) {
            return true;
        }
        return bullet.getShooter() instanceof Player && sentry.equals(bullet.getTarget());
    }

    @EventHandler(ignoreCancelled = true)
    public void onBulletHit(ProjectileHitEvent event) {
        if (!(event.getEntity() instanceof ShulkerBullet bullet)) {
            return;
        }
        Entity hit = event.getHitEntity();
        SentryBrain brain = brain(hit);
        if (brain != null && isReflectedAt(bullet, hit)) {
            event.setCancelled(true);
            reflectedHit(brain, bullet);
            return;
        }
        if (hit instanceof LivingEntity victim && bullet.getPersistentDataContainer()
                .has(WorldKeys.SENTRY_BOLT, PersistentDataType.BYTE)) {
            shortenLevitation(victim);
        }
    }

    /** The reflected bullet reaches its sentry: damage, poise, forced open shell. */
    public void reflectedHit(SentryBrain brain, ShulkerBullet bullet) {
        Shulker sentry = brain.shulker();
        ProjectileSource source = bullet.getShooter();
        bullet.remove();
        long now = Bukkit.getCurrentTick();
        brain.reflectedHit(now);
        if (tuning.reflectDamage() > 0) {
            reflecting = true;
            try {
                if (source instanceof LivingEntity living) {
                    sentry.damage(tuning.reflectDamage(), living);
                } else {
                    sentry.damage(tuning.reflectDamage());
                }
            } finally {
                reflecting = false;
            }
        }
    }

    private void shortenLevitation(LivingEntity victim) {
        int ticks = tuning.levitationTicks();
        Bukkit.getScheduler().runTask(plugin, () -> {
            PotionEffect effect = victim.getPotionEffect(PotionEffectType.LEVITATION);
            if (effect == null || effect.getDuration() <= ticks) {
                return;
            }
            victim.removePotionEffect(PotionEffectType.LEVITATION);
            if (ticks > 0) {
                victim.addPotionEffect(new PotionEffect(PotionEffectType.LEVITATION, ticks,
                        effect.getAmplifier(), effect.isAmbient(), effect.hasParticles(), effect.hasIcon()));
            }
        });
    }

    /** No cloning: a bullet striking a sentry must not duplicate it. */
    @EventHandler(ignoreCancelled = true)
    public void onClone(CreatureSpawnEvent event) {
        if (!(event.getEntity() instanceof Shulker)) {
            return;
        }
        var reason = event.getSpawnReason();
        if (reason != CreatureSpawnEvent.SpawnReason.BREEDING && reason != CreatureSpawnEvent.SpawnReason.DUPLICATION) {
            return;
        }
        for (Shulker near : event.getLocation().getNearbyEntitiesByType(Shulker.class, 2.5)) {
            if (brains.containsKey(near.getUniqueId())) {
                event.setCancelled(true);
                return;
            }
        }
    }

    // ---- damage, poise, teleport ----

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onExposedDamage(EntityDamageEvent event) {
        SentryBrain brain = brain(event.getEntity());
        if (brain != null && brain.vulnerable()) {
            event.setDamage(event.getDamage() * tuning.exposedMultiplier());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPoise(EntityDamageByEntityEvent event) {
        SentryBrain brain = brain(event.getEntity());
        if (brain == null || reflecting || event.getDamager() instanceof ShulkerBullet) {
            return;
        }
        if (brain.state() != SentryBrain.State.STAGGER) {
            brain.poiseHit(Poise.poiseDamageFor(event.getDamager()), Bukkit.getCurrentTick());
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onTeleport(EntityTeleportEvent event) {
        SentryBrain brain = brain(event.getEntity());
        if (brain == null && isSentry(event.getEntity())) {
            brain = install((Shulker) event.getEntity());
        }
        if (brain == null) {
            return;
        }
        Location to = event.getTo();
        if (to == null || to.getWorld() != event.getEntity().getWorld()
                || !TeleportClamp.allowed(brain.home(), to.getX(), to.getY(), to.getZ(), tuning.teleportRadius())) {
            event.setCancelled(true);
        }
    }

    // ---- lifecycle ----

    @EventHandler
    public void onLoad(EntitiesLoadEvent event) {
        for (Entity entity : event.getEntities()) {
            if (isSentry(entity)) {
                install((Shulker) entity);
            }
        }
    }

    @EventHandler
    public void onDeath(EntityDeathEvent event) {
        if (brains.containsKey(event.getEntity().getUniqueId())) {
            uninstall(event.getEntity());
        }
    }

    @EventHandler
    public void onRemove(EntityRemoveFromWorldEvent event) {
        if (brains.containsKey(event.getEntity().getUniqueId())) {
            uninstall(event.getEntity());
        }
    }

    public void shutdown() {
        if (ticker != null) {
            ticker.cancel();
        }
        if (scanner != null) {
            scanner.cancel();
        }
        for (SentryBrain brain : new ArrayList<>(brains.values())) {
            brain.shulker().setPeek(0f);
            uninstall(brain.shulker());
        }
        ranged.clear();
    }
}
