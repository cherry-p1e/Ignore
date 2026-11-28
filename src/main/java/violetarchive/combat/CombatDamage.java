package violetarchive.combat;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

/**
 * Damage through a real {@link DamageSource}, so armour, Protection, death
 * messages, shields and protection plugins all behave as with vanilla mobs.
 */
public final class CombatDamage {
    /** True while a blockable hit is being applied (read by {@link BlockableHits}). */
    static boolean applyingBlockable;

    private CombatDamage() {
    }

    /**
     * @param attacker the enemy (credited for the kill and aggro)
     * @param direct   the thing that touched the victim (the enemy itself or a
     *                 display/projectile entity); its position decides whether
     *                 a raised shield faces the hit
     * @param blockable false = knock a raised shield down first (red signal)
     */
    public static void hit(LivingEntity attacker, Entity direct, LivingEntity victim, double amount, boolean blockable) {
        if (!blockable && victim instanceof Player player && player.isBlocking()) {
            breakShield(player, 40);
        }
        DamageSource source = DamageSource.builder(DamageType.MOB_ATTACK)
                .withCausingEntity(attacker)
                .withDirectEntity(direct == null ? attacker : direct)
                .build();
        apply(victim, amount, source, blockable);
    }

    /** Hit from a point in space (falling block, shockwave) credited to the attacker. */
    public static void hitFrom(LivingEntity attacker, Location from, LivingEntity victim, double amount, boolean blockable) {
        if (!blockable && victim instanceof Player player && player.isBlocking()) {
            breakShield(player, 40);
        }
        DamageSource source = DamageSource.builder(DamageType.MOB_ATTACK)
                .withCausingEntity(attacker)
                .withDirectEntity(attacker)
                .withDamageLocation(from)
                .build();
        apply(victim, amount, source, blockable);
    }

    private static void apply(LivingEntity victim, double amount, DamageSource source, boolean blockable) {
        boolean outer = applyingBlockable;
        applyingBlockable = blockable;
        try {
            victim.damage(amount, source);
        } finally {
            applyingBlockable = outer;
        }
    }

    /** Visible, audible shield knock-down with a vanilla-style cooldown overlay. */
    public static void breakShield(Player player, int cooldownTicks) {
        player.clearActiveItem();
        player.setCooldown(Material.SHIELD, cooldownTicks);
        player.getWorld().playSound(player.getLocation(), Sound.ITEM_SHIELD_BREAK, SoundCategory.PLAYERS, 1f, 0.8f);
    }

    /** Horizontal push away from a point; respects knockback resistance. */
    public static void pushAway(LivingEntity victim, Location from, double strength) {
        Vector d = victim.getLocation().toVector().subtract(from.toVector()).setY(0);
        if (d.lengthSquared() < 1e-4) {
            d = new Vector(1, 0, 0);
        }
        d.normalize();
        victim.knockback(strength, -d.getX(), -d.getZ());
    }

    /** True when the player is blocking with the shield facing {@code from} (front 180 degrees). */
    public static boolean shieldFaces(Player player, Location from) {
        if (!player.isBlocking()) {
            return false;
        }
        Vector look = player.getLocation().getDirection().setY(0);
        Vector to = from.toVector().subtract(player.getLocation().toVector()).setY(0);
        return look.lengthSquared() > 0 && to.lengthSquared() > 0 && look.normalize().dot(to.normalize()) > 0;
    }

    /** Vanilla-style jump crit: falling, airborne, charged swing. */
    public static boolean isJumpCrit(Player player) {
        return player.getFallDistance() > 0 && !player.isOnGround() && AttackStrength.of(player) >= 0.9f;
    }
}
