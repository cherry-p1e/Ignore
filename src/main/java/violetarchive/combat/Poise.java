package violetarchive.combat;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.inventory.ItemStack;

/**
 * Hidden "stance" resource. Hits drain it; at zero the owner staggers and the
 * value refills. Regeneration starts only after {@code regenDelay} ticks
 * without hits, so pressure pays off.
 */
public final class Poise {
    private final double max;
    private final int regenDelay;
    private final double regenPerTick;
    private double value;
    private long lastHit;

    public Poise(double max, int regenDelayTicks, double regenPerTick) {
        this.max = max;
        this.value = max;
        this.regenDelay = regenDelayTicks;
        this.regenPerTick = regenPerTick;
    }

    /** @return true if this hit broke poise (caller starts the stagger). */
    public boolean damage(double amount) {
        lastHit = Bukkit.getCurrentTick();
        value -= amount;
        if (value <= 0) {
            value = max;
            return true;
        }
        return false;
    }

    public void tick() {
        if (Bukkit.getCurrentTick() - lastHit > regenDelay) {
            value = Math.min(max, value + regenPerTick);
        }
    }

    public double fraction() {
        return value / max;
    }

    public void reset() {
        value = max;
    }

    /**
     * Default poise damage by what hit: axe 30, jump crit 25, sword/trident 15,
     * arrow 5, anything else 6. Projectiles get 5 unless reflected (caller decides).
     */
    public static double poiseDamageFor(Entity damager) {
        if (damager instanceof Projectile) {
            return 5;
        }
        if (!(damager instanceof Player player)) {
            return 6;
        }
        ItemStack hand = player.getInventory().getItemInMainHand();
        Material type = hand.getType();
        double base;
        if (Tag.ITEMS_AXES.isTagged(type)) {
            base = 30;
        } else if (Tag.ITEMS_SWORDS.isTagged(type) || type == Material.TRIDENT || type == Material.MACE) {
            base = 15;
        } else {
            base = 6;
        }
        if (CombatDamage.isJumpCrit(player)) {
            base = Math.max(base, 25) + 5;
        }
        return base * Math.max(0.2, player.getAttackCooldown());
    }
}
