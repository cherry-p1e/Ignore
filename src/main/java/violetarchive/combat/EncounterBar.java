package violetarchive.combat;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;

/**
 * Vanilla-style boss bar shown only to players near the boss. Call
 * {@link #update} every 10 ticks and {@link #hideAll} on death, unload and
 * disable. For bosses only, like the Wither and the Dragon.
 */
public final class EncounterBar {
    private final BossBar bar;
    private final double radius;
    private final Set<UUID> viewers = new HashSet<>();

    public EncounterBar(Component name, BossBar.Color color, BossBar.Overlay overlay, double radius) {
        this.bar = BossBar.bossBar(name, 1f, color, overlay);
        this.radius = radius;
    }

    public BossBar bar() {
        return bar;
    }

    public void update(LivingEntity boss) {
        double max = boss.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH) == null ? 20
                : boss.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH).getValue();
        bar.progress((float) Math.max(0, Math.min(1, boss.getHealth() / max)));
        Location at = boss.getLocation();
        Set<UUID> now = new HashSet<>();
        for (Player p : at.getNearbyPlayers(radius)) {
            now.add(p.getUniqueId());
            if (viewers.add(p.getUniqueId())) {
                p.showBossBar(bar);
            }
        }
        for (UUID id : new HashSet<>(viewers)) {
            if (!now.contains(id)) {
                viewers.remove(id);
                Player p = Bukkit.getPlayer(id);
                if (p != null) {
                    p.hideBossBar(bar);
                }
            }
        }
    }

    public void hideAll() {
        for (UUID id : viewers) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                p.hideBossBar(bar);
            }
        }
        viewers.clear();
    }
}
