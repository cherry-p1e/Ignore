package violetarchive.item;

import java.util.Collection;
import java.util.Set;
import io.papermc.paper.registry.keys.tags.DamageTypeTagKeys;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.ShulkerBullet;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.projectiles.ProjectileSource;
import org.bukkit.util.Vector;
import violetarchive.combat.StaggerHub;
import violetarchive.fx.Signals;

/**
 * The Watcher's Blade perfect parry. Raising the blade (right click) blocks
 * like a shield through its {@code blocks_attacks} component. A hit from the
 * front that lands within the parry window after raising is cancelled
 * outright: the attacker is staggered ({@link StaggerHub#parried}) or, for an
 * ordinary mob, pushed back; a shulker bullet flies back at its shooter. The
 * blade then cools down (vanilla cooldown overlay) so parries cannot be
 * spammed. Later hits are simply blocked by vanilla.
 */
public final class BladeParry implements Listener {
    /** BYTE on a shulker bullet sent back by a parry. */
    public static final NamespacedKey REFLECTED = new NamespacedKey("violetarchive", "reflected_bullet");

    private Collection<DamageType> bypass;

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        Entity direct = event.getDamager();
        if (direct == player || player.getGameMode() == GameMode.SPECTATOR || bypasses(event)) {
            return;
        }
        ItemStack active = player.getActiveItem();
        boolean raised = player.isHandRaised() && ArchiveItems.isBlade(active);
        if (!raised) {
            return;
        }
        Location source = direct.getLocation();
        Vector look = player.getLocation().getDirection();
        Vector to = source.toVector().subtract(player.getLocation().toVector());
        boolean frontal = ParryWindow.frontal(look.getX(), look.getZ(), to.getX(), to.getZ());
        ItemSettings settings = ItemSettings.current();
        ParryWindow.Outcome outcome = ParryWindow.decide(true, player.getActiveItemUsedTime(),
                settings.parryWindowTicks(), player.hasCooldown(active), frontal);
        if (outcome != ParryWindow.Outcome.PARRY) {
            return;
        }
        event.setCancelled(true);
        parry(player, active, direct);
    }

    /** A reflected bullet that hits an archive enemy also breaks its poise. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onReflectedHit(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof ShulkerBullet bullet)
                || !bullet.getPersistentDataContainer().has(REFLECTED, PersistentDataType.BYTE)) {
            return;
        }
        if (bullet.getShooter() instanceof Player player) {
            StaggerHub.poiseHit(event.getEntity(), player, ItemSettings.current().reflectPoise());
        }
    }

    private void parry(Player player, ItemStack blade, Entity direct) {
        Entity attacker = direct;
        if (direct instanceof Projectile projectile && projectile.getShooter() instanceof Entity shooter) {
            attacker = shooter;
        }
        World world = player.getWorld();
        Location at = player.getEyeLocation().add(player.getLocation().getDirection().multiply(0.6));
        Signals.stagger(at);
        world.playSound(player.getLocation(), Sound.ITEM_SHIELD_BLOCK, SoundCategory.PLAYERS, 1.0f, 1.3f);
        world.playSound(player.getLocation(), Sound.BLOCK_ANVIL_LAND, SoundCategory.PLAYERS, 0.35f, 2.0f);
        if (direct instanceof ShulkerBullet bullet) {
            if (attacker != direct && attacker.isValid()) {
                reflect(bullet.getLocation(), player, attacker);
            }
            bullet.remove();
        }
        boolean staggered = attacker != player && StaggerHub.parried(attacker, player);
        if (!staggered && attacker instanceof Mob mob && attacker.getWorld() == world) {
            push(mob, player.getLocation(), ItemSettings.current().parryKnockback());
        }
        player.setCooldown(blade, ItemSettings.current().parryCooldownTicks());
    }

    /**
     * Spawns a bullet at {@code at} flying at {@code target}, owned by
     * {@code shooter}, and marks it as reflected. Public so the self test can
     * run it without a player.
     */
    public static ShulkerBullet reflect(Location at, ProjectileSource shooter, Entity target) {
        World world = at.getWorld();
        ShulkerBullet bullet = world.spawn(at, ShulkerBullet.class, spawned -> {
            spawned.setShooter(shooter);
            spawned.setTarget(target);
            spawned.getPersistentDataContainer().set(REFLECTED, PersistentDataType.BYTE, (byte) 1);
        });
        world.playSound(at, Sound.ENTITY_SHULKER_SHOOT, SoundCategory.PLAYERS, 0.8f, 1.6f);
        Signals.arcane(at, 8);
        return bullet;
    }

    /** Horizontal shove away from {@code from}, with a small hop. */
    static void push(LivingEntity living, Location from, double strength) {
        Vector away = living.getLocation().toVector().subtract(from.toVector()).setY(0);
        if (away.lengthSquared() < 1.0E-6) {
            away = from.getDirection().setY(0);
        }
        if (away.lengthSquared() < 1.0E-6) {
            return;
        }
        away.normalize().multiply(strength).setY(0.25);
        living.setVelocity(living.getVelocity().add(away));
    }

    private boolean bypasses(EntityDamageByEntityEvent event) {
        if (bypass == null) {
            try {
                bypass = Registry.DAMAGE_TYPE.getTag(DamageTypeTagKeys.BYPASSES_SHIELD).resolve(Registry.DAMAGE_TYPE);
            } catch (RuntimeException missing) {
                bypass = Set.of();
            }
        }
        return bypass.contains(event.getDamageSource().getDamageType());
    }
}
