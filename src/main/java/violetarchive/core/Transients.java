package violetarchive.core;

import java.util.Collection;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Set;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.persistence.PersistentDataType;

/**
 * Every visual-only entity the plugin spawns (displays, interaction hitboxes,
 * markers) goes through {@link #tag}. Such entities are non-persistent and
 * carry a PDC tag, so a crash can never leave them in the world: anything
 * tagged that still loads from disk is removed, and {@link #removeAll} wipes
 * the rest on disable.
 */
public final class Transients implements Listener {
    public static final NamespacedKey TAG = new NamespacedKey("violetarchive", "transient");
    private static final Set<Entity> LIVE = new LinkedHashSet<>();

    /** Mark as transient: non-persistent, tagged, tracked. Returns the entity. */
    public static <T extends Entity> T tag(T entity) {
        entity.setPersistent(false);
        entity.getPersistentDataContainer().set(TAG, PersistentDataType.BYTE, (byte) 1);
        LIVE.add(entity);
        return entity;
    }

    public static boolean isTransient(Entity entity) {
        return entity.getPersistentDataContainer().has(TAG, PersistentDataType.BYTE);
    }

    /** Remove one transient entity now. Null-safe. */
    public static void remove(Entity entity) {
        if (entity == null) {
            return;
        }
        LIVE.remove(entity);
        entity.remove();
    }

    public static void removeAll(Collection<? extends Entity> entities) {
        for (Entity entity : entities) {
            remove(entity);
        }
    }

    /** Disable path: remove every tracked transient and any tagged entity in loaded chunks. */
    public static void removeAll() {
        for (Entity entity : LIVE) {
            entity.remove();
        }
        LIVE.clear();
        for (World world : Bukkit.getWorlds()) {
            for (Entity entity : world.getEntities()) {
                if (isTransient(entity)) {
                    entity.remove();
                }
            }
        }
    }

    /** Drops references to entities that died or unloaded. Called by the plugin every few seconds. */
    public static void prune() {
        Iterator<Entity> it = LIVE.iterator();
        while (it.hasNext()) {
            if (!it.next().isValid()) {
                it.remove();
            }
        }
    }

    @EventHandler
    public void onLoad(EntitiesLoadEvent event) {
        for (Entity entity : event.getEntities()) {
            if (isTransient(entity)) {
                entity.remove();
            }
        }
    }
}
