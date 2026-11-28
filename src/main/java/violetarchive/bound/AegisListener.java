package violetarchive.bound;

import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import violetarchive.combat.CombatDamage;
import violetarchive.fx.Signals;

/**
 * The Custodian's Aegis: a melee hit that the raised Aegis blocks (the
 * attacker stands in front of it) throws the attacker back, the way the
 * Custodians held the archive doors. Blocking itself is vanilla.
 */
final class AegisListener implements Listener {
    private static final double MELEE_RANGE = 5;
    private final BoundTuning tuning;

    AegisListener(BoundTuning tuning) {
        this.tuning = tuning;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlocked(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player player) || !player.isBlocking()) {
            return;
        }
        if (!BoundLoot.isAegis(player.getActiveItem())) {
            return;
        }
        Entity damager = event.getDamager();
        if (!(damager instanceof LivingEntity attacker) || attacker == player
                || attacker.getWorld() != player.getWorld()
                || attacker.getLocation().distanceSquared(player.getLocation()) > MELEE_RANGE * MELEE_RANGE) {
            return;
        }
        if (!CombatDamage.shieldFaces(player, attacker.getLocation())) {
            return;
        }
        Location at = player.getLocation();
        CombatDamage.pushAway(attacker, at, tuning.custodian().aegisKnockback());
        player.getWorld().playSound(at, Sound.ITEM_SHIELD_BLOCK, SoundCategory.PLAYERS, 1f, 0.6f);
        player.getWorld().playSound(at, Sound.BLOCK_AMETHYST_BLOCK_HIT, SoundCategory.PLAYERS, 1f, 0.8f);
        Signals.blockable(attacker.getEyeLocation(), 6);
    }
}
