package violetarchive.combat;

import io.papermc.paper.event.player.PlayerShieldDisableEvent;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;

/**
 * A blockable hit (white signal) is answered by a raised shield and nothing else.
 * Vanilla would also disable the shield for 5 s when the attacker holds an axe
 * (the Custodian does), turning every blocked Bash or Sweep into a shield break.
 * Only the red, unblockable attacks knock a shield down ({@link CombatDamage#breakShield}).
 */
public final class BlockableHits implements Listener {
    @EventHandler(ignoreCancelled = true)
    public void onShieldDisable(PlayerShieldDisableEvent event) {
        if (CombatDamage.applyingBlockable) {
            event.setCancelled(true);
        }
    }
}
