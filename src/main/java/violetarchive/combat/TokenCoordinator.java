package violetarchive.combat;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Attack tokens for one kind of attack. At most {@code maxHolders} enemies may
 * attack the same target at once, and a new token for that target is granted
 * only {@code gapTicks} after the previous grant, so wind-ups never start in
 * the same instant. Pure bookkeeping: the caller passes the current tick.
 */
public final class TokenCoordinator {
    /** Server-wide melee pool shared by every enemy family: at most 2 melee attackers per player. */
    public static final TokenCoordinator SHARED_MELEE = new TokenCoordinator(2, 10);
    /** Server-wide ranged pool: at most 1 telegraphed projectile/spell per player. */
    public static final TokenCoordinator SHARED_RANGED = new TokenCoordinator(1, 10);

    private final int maxHolders;
    private final int gapTicks;
    private final TokenCoordinator parent;
    private final Map<UUID, Set<UUID>> holders = new HashMap<>();
    private final Map<UUID, Long> lastGrant = new HashMap<>();

    public TokenCoordinator(int maxHolders, int gapTicks) {
        this(maxHolders, gapTicks, null);
    }

    /**
     * A family pool whose grants also need a token from {@code parent} (one of
     * the shared pools), so a mixed group never exceeds the server-wide limit.
     */
    public TokenCoordinator(int maxHolders, int gapTicks, TokenCoordinator parent) {
        this.maxHolders = Math.max(1, maxHolders);
        this.gapTicks = Math.max(0, gapTicks);
        this.parent = parent;
    }

    /** True if {@link #tryAcquire} would succeed now for a new attacker. */
    public boolean available(UUID target, long now) {
        Set<UUID> set = holders.get(target);
        int count = set == null ? 0 : set.size();
        if (count >= maxHolders) {
            return false;
        }
        Long last = lastGrant.get(target);
        // now < last: a caller on another clock (self tests); never block on it.
        boolean gapOk = last == null || now < last || now - last >= gapTicks;
        return gapOk && (parent == null || parent.available(target, now));
    }

    /** Grants a token to {@code attacker}; a holder asking again keeps its token. */
    public boolean tryAcquire(UUID target, UUID attacker, long now) {
        Set<UUID> set = holders.get(target);
        if (set != null && set.contains(attacker)) {
            return true;
        }
        if (!available(target, now)) {
            return false;
        }
        if (parent != null && !parent.tryAcquire(target, attacker, now)) {
            return false;
        }
        holders.computeIfAbsent(target, k -> new HashSet<>()).add(attacker);
        lastGrant.put(target, now);
        return true;
    }

    /** Frees every token the attacker holds (end of attack, stagger, death, unload). */
    public void release(UUID attacker) {
        if (parent != null) {
            parent.release(attacker);
        }
        Iterator<Map.Entry<UUID, Set<UUID>>> it = holders.entrySet().iterator();
        while (it.hasNext()) {
            Set<UUID> set = it.next().getValue();
            set.remove(attacker);
            if (set.isEmpty()) {
                it.remove();
            }
        }
    }

    public boolean holds(UUID attacker) {
        for (Set<UUID> set : holders.values()) {
            if (set.contains(attacker)) {
                return true;
            }
        }
        return false;
    }

    public int holderCount(UUID target) {
        Set<UUID> set = holders.get(target);
        return set == null ? 0 : set.size();
    }

    /** Ticks since the last grant against this target, or -1 if none. */
    public long sinceLastGrant(UUID target, long now) {
        Long last = lastGrant.get(target);
        return last == null ? -1 : now - last;
    }

    /** Forget a target that left (quit, died, changed world). */
    public void forgetTarget(UUID target) {
        if (parent != null) {
            parent.forgetTarget(target);
        }
        holders.remove(target);
        lastGrant.remove(target);
    }

    public void clear() {
        if (parent != null) {
            for (Set<UUID> set : holders.values()) {
                for (UUID attacker : set) {
                    parent.release(attacker);
                }
            }
        }
        holders.clear();
        lastGrant.clear();
    }

    public int maxHolders() {
        return maxHolders;
    }

    public int gapTicks() {
        return gapTicks;
    }
}
