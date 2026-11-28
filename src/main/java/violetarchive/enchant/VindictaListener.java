package violetarchive.enchant;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.ShulkerBullet;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;
import violetarchive.Keys;
import violetarchive.fx.Signals;
import violetarchive.item.ItemSettings;

/**
 * Vindicta (chestplate or elytra): when a living attacker hurts the wearer,
 * in melee or with a projectile it shot, there is a chance to fire a marked
 * shulker bullet back at it. One bullet per wearer per cooldown. The bullet
 * hits for a fixed amount, lifts the target briefly and nudges it away.
 * Unmarked shulker bullets, including the sentry's, stay vanilla.
 */
public final class VindictaListener implements Listener {
    private final JavaPlugin plugin;
    private final Map<UUID, Integer> readyAt = new HashMap<>();

    public VindictaListener(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player player)
                || !ArchiveEnchants.has(player.getInventory().getChestplate(), ArchiveEnchants.VINDICTA)) {
            return;
        }
        LivingEntity attacker = attacker(event.getDamager());
        if (attacker == null || attacker == player) {
            return;
        }
        ItemSettings settings = ItemSettings.current();
        if (!ready(player.getUniqueId(), Bukkit.getCurrentTick())
                || ThreadLocalRandom.current().nextDouble() >= settings.vindictaChance()) {
            return;
        }
        if (launch(player, attacker) != null) {
            readyAt.put(player.getUniqueId(), Bukkit.getCurrentTick() + settings.vindictaCooldownTicks());
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        readyAt.remove(event.getPlayer().getUniqueId());
    }

    /** The living entity behind a hit: the melee attacker, or the shooter of a projectile. */
    public static LivingEntity attacker(Entity damager) {
        if (damager instanceof LivingEntity living) {
            return living;
        }
        if (damager instanceof Projectile projectile && projectile.getShooter() instanceof LivingEntity shooter) {
            return shooter;
        }
        return null;
    }

    /** True if the wearer's cooldown has passed at server tick {@code now}. */
    public boolean ready(UUID wearer, int now) {
        Integer at = readyAt.get(wearer);
        return at == null || now >= at;
    }

    /**
     * Fires the marked bullet at {@code attacker}, with a purple flash and a
     * high ring at the wearer's chest. Returns null if the wearer has no
     * Vindicta or the target is gone.
     */
    public ShulkerBullet launch(Player player, LivingEntity attacker) {
        ItemStack chest = player.getInventory().getChestplate();
        if (!ArchiveEnchants.has(chest, ArchiveEnchants.VINDICTA)) {
            return null;
        }
        if (attacker == null || attacker == player || !attacker.isValid()) {
            return null;
        }
        Vector direction = attacker.getEyeLocation().toVector().subtract(player.getEyeLocation().toVector());
        if (direction.lengthSquared() < 1.0E-6) {
            direction = new Vector(0, 0, 1);
        } else {
            direction.normalize();
        }
        ShulkerBullet bullet = player.launchProjectile(ShulkerBullet.class, direction, spawned -> {
            spawned.setTarget(attacker);
            spawned.getPersistentDataContainer().set(Keys.VINDICTA_BULLET, PersistentDataType.BYTE, (byte) 1);
        });
        var chestAt = player.getLocation().add(0, 1.2, 0);
        Signals.arcane(chestAt, 10);
        Signals.projectileRing(chestAt);
        return bullet;
    }

    @EventHandler(ignoreCancelled = true)
    public void onBullet(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof ShulkerBullet bullet)
                || !bullet.getPersistentDataContainer().has(Keys.VINDICTA_BULLET, PersistentDataType.BYTE)) {
            return;
        }
        event.setDamage(ItemSettings.current().vindictaDamage());
        UUID targetId = event.getEntity().getUniqueId();
        UUID wearerId = bullet.getShooter() instanceof Entity shooter ? shooter.getUniqueId() : null;
        Bukkit.getScheduler().runTask(plugin, () -> apply(targetId, wearerId));
    }

    private static void apply(UUID targetId, UUID wearerId) {
        if (!(Bukkit.getEntity(targetId) instanceof LivingEntity living) || !living.isValid()) {
            return;
        }
        living.removePotionEffect(PotionEffectType.LEVITATION);
        living.addPotionEffect(new PotionEffect(PotionEffectType.LEVITATION,
                ItemSettings.current().levitationTicks(), 0, false, false, true));
        Entity wearer = wearerId == null ? null : Bukkit.getEntity(wearerId);
        if (wearer == null) {
            return;
        }
        Vector away = living.getLocation().toVector().subtract(wearer.getLocation().toVector());
        away.setY(0);
        if (away.lengthSquared() < 1.0E-6) {
            return;
        }
        away.normalize().multiply(0.12);
        Vector velocity = living.getVelocity();
        velocity.setX(velocity.getX() + away.getX());
        velocity.setZ(velocity.getZ() + away.getZ());
        living.setVelocity(velocity);
    }
}
