package violetarchive.bound;

import io.papermc.paper.event.entity.EntityKnockbackEvent;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.Tag;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import violetarchive.combat.Poise;

/**
 * Hits on the Bound: the Custodian's guard (front arc blocks with a clang),
 * extra damage while staggered, poise, rage, interrupting the Scribe's
 * Binding Script, retaliation, Pages flinching, and super armour (no
 * knockback during the Cleave).
 */
final class BoundCombat implements Listener {
    private final BoundService service;

    BoundCombat(BoundService service) {
        this.service = service;
    }

    /** The guard: frontal hits on a guarding Custodian are blocked outright. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onGuard(EntityDamageByEntityEvent event) {
        if (!(service.brain(event.getEntity()) instanceof CustodianBrain custodian) || !custodian.guarding()) {
            return;
        }
        Entity source = event.getDamager();
        Location me = custodian.mob().getLocation();
        Location from = source.getLocation();
        if (!GuardArc.covers(custodian.yaw(), from.getX() - me.getX(), from.getZ() - me.getZ(),
                service.tuning().custodian().guardArc())) {
            return;
        }
        event.setCancelled(true);
        Location shield = me.clone().add(CustodianBrain.forward(custodian.yaw()).multiply(0.6)).add(0, 1.1, 0);
        me.getWorld().playSound(shield, Sound.ITEM_SHIELD_BLOCK, SoundCategory.HOSTILE, 1f, 0.9f);
        me.getWorld().playSound(shield, Sound.BLOCK_ANVIL_PLACE, SoundCategory.HOSTILE, 0.35f, 1.8f);
        me.getWorld().spawnParticle(Particle.CRIT, shield, 10, 0.2, 0.25, 0.2, 0.25);
        Player player = playerOf(source);
        double poise = service.tuning().custodian().guardPoise();
        if (source instanceof Player p && Tag.ITEMS_AXES.isTagged(p.getInventory().getItemInMainHand().getType())) {
            poise = Poise.poiseDamageFor(p);
        }
        if (player != null && !custodian.returning()) {
            custodian.mob().setTarget(player);
        }
        custodian.poiseHit(poise, service.now());
    }

    /** Staggered Bound take extra damage. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onStaggered(EntityDamageEvent event) {
        BoundBrain brain = service.brain(event.getEntity());
        if (brain != null && brain.staggered()) {
            double mult = brain instanceof CustodianBrain
                    ? service.tuning().custodian().staggerMultiplier()
                    : service.tuning().scribe().staggerMultiplier();
            event.setDamage(event.getDamage() * mult);
        }
    }

    /** After a hit landed: poise, rage, interrupts, retaliation; Pages flinch. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamaged(EntityDamageEvent event) {
        long now = service.now();
        PageBrain page = service.page(event.getEntity());
        if (page != null) {
            if (page.vex().getHealth() - event.getFinalDamage() > 0) {
                page.stagger(now);
            }
            return;
        }
        BoundBrain brain = service.brain(event.getEntity());
        if (brain == null) {
            return;
        }
        double after = brain.mob().getHealth() - event.getFinalDamage();
        brain.onDamaged(after, now);
        if (!(event instanceof EntityDamageByEntityEvent byEntity) || after <= 0) {
            return;
        }
        Entity damager = byEntity.getDamager();
        Player player = playerOf(damager);
        if (player != null && BoundBrain.eligible(player) && !brain.returning()) {
            brain.mob().setTarget(player);
        }
        if (InkBolt.applying == null) {
            brain.poiseHit(Poise.poiseDamageFor(damager), now);
        }
    }

    /** Super armour: no knockback during the Cleave. */
    @EventHandler(ignoreCancelled = true)
    public void onKnockback(EntityKnockbackEvent event) {
        if (service.brain(event.getEntity()) instanceof CustodianBrain custodian && custodian.superArmour()) {
            event.setCancelled(true);
        }
    }

    static Player playerOf(Entity damager) {
        if (damager instanceof Player p) {
            return p;
        }
        if (damager instanceof Projectile projectile && projectile.getShooter() instanceof Player p) {
            return p;
        }
        return null;
    }

}
