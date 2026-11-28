package violetarchive.boss;

import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Shulker;
import org.bukkit.entity.ShulkerBullet;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityTeleportEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.event.world.EntitiesUnloadEvent;
import org.bukkit.projectiles.ProjectileSource;
import violetarchive.combat.Poise;

/**
 * Bukkit events for the Watcher: discovery on load, no teleports, no vanilla
 * bullets, damage multipliers and poise, shattering lifted blocks, death,
 * unload cleanup and the crash journal.
 */
final class WatcherListener implements Listener {
    private final WatcherModule module;

    WatcherListener(WatcherModule module) {
        this.module = module;
    }

    @EventHandler
    public void onEntitiesLoad(EntitiesLoadEvent event) {
        for (Entity entity : event.getEntities()) {
            if (WatcherModule.isWatcher(entity)) {
                module.register((Shulker) entity);
            }
        }
    }

    @EventHandler
    public void onEntitiesUnload(EntitiesUnloadEvent event) {
        for (Entity entity : event.getEntities()) {
            Encounter e = module.encounter(entity);
            if (e != null) {
                module.forget(e, false);
            }
        }
    }

    @EventHandler
    public void onChunkLoad(ChunkLoadEvent event) {
        Chunk chunk = event.getChunk();
        Bukkit.getScheduler().runTask(module.plugin(), () -> {
            if (chunk.isLoaded()) {
                BlockJournal.restoreChunk(chunk, module.plugin().getLogger(), module::held);
            }
        });
    }

    @EventHandler
    public void onChunkUnload(ChunkUnloadEvent event) {
        Chunk chunk = event.getChunk();
        for (Encounter e : module.known().toArray(Encounter[]::new)) {
            e.restoreInChunk(chunk.getX(), chunk.getZ(), chunk.getWorld());
        }
    }

    /** The Watcher never teleports, whatever vanilla shulker logic wants. */
    @EventHandler(ignoreCancelled = true)
    public void onTeleport(EntityTeleportEvent event) {
        if (WatcherModule.isWatcher(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    /** Fallback for the removed vanilla attack goal: no shulker bullets from a watcher. */
    @EventHandler(ignoreCancelled = true)
    public void onLaunch(ProjectileLaunchEvent event) {
        if (event.getEntity() instanceof ShulkerBullet bullet && bullet.getShooter() instanceof Entity shooter
                && WatcherModule.isWatcher(shooter)) {
            event.setCancelled(true);
        }
    }

    /** Invulnerable during the phase shift; extra damage while exposed or staggered. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        Encounter e = module.encounter(event.getEntity());
        if (e == null) {
            return;
        }
        if (e.invulnerable()) {
            event.setCancelled(true);
            return;
        }
        double m = e.damageMultiplier();
        if (m != 1.0) {
            event.setDamage(event.getDamage() * m);
        }
    }

    /** Player hits drain poise and wake a dormant watcher. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent event) {
        Encounter e = module.encounter(event.getEntity());
        if (e == null) {
            return;
        }
        Entity damager = event.getDamager();
        Player by = null;
        if (damager instanceof Player p) {
            by = p;
        } else if (damager instanceof Projectile projectile) {
            ProjectileSource source = projectile.getShooter();
            if (source instanceof Player p) {
                by = p;
            }
        }
        if (by == null) {
            return;
        }
        e.poiseHit(by, Poise.poiseDamageFor(damager));
    }

    /** A melee swing at a lifted block's hitbox shatters it. */
    @EventHandler(ignoreCancelled = true)
    public void onSwing(PrePlayerAttackEntityEvent event) {
        if (!(event.getAttacked() instanceof Interaction hitbox)) {
            return;
        }
        for (Encounter e : module.activeEncounters().toArray(Encounter[]::new)) {
            LiftedBlock lb = e.byHitbox(hitbox.getUniqueId());
            if (lb != null) {
                event.setCancelled(true);
                e.shatter(lb, event.getPlayer());
                return;
            }
        }
    }

    @EventHandler
    public void onDeath(EntityDeathEvent event) {
        Encounter e = module.encounter(event.getEntity());
        if (e != null) {
            module.forget(e, true);
        }
    }
}
