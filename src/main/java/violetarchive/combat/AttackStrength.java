package violetarchive.combat;

import com.destroystokyo.paper.event.player.PlayerAttackEntityCooldownResetEvent;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

/**
 * The charge of a player's melee swing as it was when the swing started.
 * <p>
 * The server resets the attack cooldown before it applies the damage, so
 * inside an {@code EntityDamageByEntityEvent} {@link Player#getAttackCooldown()}
 * is already about 0 and every hit would count as a spam click. Paper reports
 * the charge right before that reset ({@link PlayerAttackEntityCooldownResetEvent});
 * it is kept for the tick of the swing and read by {@link Poise} and
 * {@link CombatDamage#isJumpCrit}.
 */
public final class AttackStrength implements Listener {
    private record Swing(int tick, float strength) {
    }

    private static final Map<UUID, Swing> SWINGS = new HashMap<>();

    @EventHandler(priority = EventPriority.MONITOR)
    public void onReset(PlayerAttackEntityCooldownResetEvent event) {
        SWINGS.put(event.getPlayer().getUniqueId(), new Swing(Bukkit.getCurrentTick(), event.getCooledAttackStrength()));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        SWINGS.remove(event.getPlayer().getUniqueId());
    }

    /** The charge (0..1) of the swing this player made this tick, or the live cooldown otherwise. */
    public static float of(Player player) {
        Swing swing = SWINGS.get(player.getUniqueId());
        return swing == null
                ? player.getAttackCooldown()
                : resolve(swing.tick(), swing.strength(), Bukkit.getCurrentTick(), player.getAttackCooldown());
    }

    /** Pure rule: a swing recorded in the current tick wins over the (already reset) live value. */
    static float resolve(int recordedTick, float recorded, int now, float live) {
        return recordedTick == now ? recorded : live;
    }

    public static void clear() {
        SWINGS.clear();
    }
}
