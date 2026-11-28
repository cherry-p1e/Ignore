package violetarchive.combat;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

/**
 * Cross-module hook so a parry (Watcher's Blade) or a reflected projectile can
 * stagger any custom enemy without knowing its module. Enemy modules
 * {@link #register} a handler for each live enemy and {@link #unregister} it on
 * death/unload; item modules call {@link #parried} or {@link #poiseHit}.
 */
public final class StaggerHub {
    /** (player who caused it, poise damage; {@link Double#POSITIVE_INFINITY} = guaranteed stagger). */
    private static final Map<UUID, BiConsumer<Player, Double>> HANDLERS = new HashMap<>();

    private StaggerHub() {
    }

    public static void register(Entity enemy, BiConsumer<Player, Double> handler) {
        HANDLERS.put(enemy.getUniqueId(), handler);
    }

    public static void unregister(Entity enemy) {
        HANDLERS.remove(enemy.getUniqueId());
    }

    public static boolean isRegistered(Entity entity) {
        return entity != null && HANDLERS.containsKey(entity.getUniqueId());
    }

    /** A perfect parry against this enemy's attack: guaranteed stagger. */
    public static boolean parried(Entity enemy, Player by) {
        return poiseHit(enemy, by, Double.POSITIVE_INFINITY);
    }

    /** Extra poise damage (e.g. a reflected bullet). Returns false if the entity is not a custom enemy. */
    public static boolean poiseHit(Entity enemy, Player by, double amount) {
        if (enemy == null) {
            return false;
        }
        BiConsumer<Player, Double> handler = HANDLERS.get(enemy.getUniqueId());
        if (handler == null) {
            return false;
        }
        handler.accept(by, amount);
        return true;
    }

    public static void clear() {
        HANDLERS.clear();
    }
}
