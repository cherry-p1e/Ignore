package violetarchive.combat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class TokenCoordinatorTest {
    private final UUID player = UUID.randomUUID();
    private final UUID a = UUID.randomUUID();
    private final UUID b = UUID.randomUUID();
    private final UUID c = UUID.randomUUID();

    @Test
    void atMostTwoAttackersPerTarget() {
        TokenCoordinator tokens = new TokenCoordinator(2, 10);
        assertTrue(tokens.tryAcquire(player, a, 0));
        assertTrue(tokens.tryAcquire(player, b, 10));
        assertFalse(tokens.tryAcquire(player, c, 40));
        assertEquals(2, tokens.holderCount(player));
        tokens.release(a);
        assertTrue(tokens.tryAcquire(player, c, 41));
    }

    @Test
    void telegraphsAreSpacedApart() {
        TokenCoordinator tokens = new TokenCoordinator(2, 10);
        assertTrue(tokens.tryAcquire(player, a, 100));
        assertFalse(tokens.available(player, 109));
        assertFalse(tokens.tryAcquire(player, b, 109));
        assertTrue(tokens.tryAcquire(player, b, 110));
        assertEquals(0, tokens.sinceLastGrant(player, 110));
    }

    @Test
    void holderKeepsItsTokenAndTargetsAreSeparate() {
        TokenCoordinator tokens = new TokenCoordinator(1, 10);
        UUID other = UUID.randomUUID();
        assertTrue(tokens.tryAcquire(player, a, 0));
        assertTrue(tokens.tryAcquire(player, a, 1));
        assertTrue(tokens.tryAcquire(other, b, 1));
        assertTrue(tokens.holds(a));
        tokens.release(a);
        assertFalse(tokens.holds(a));
        assertEquals(0, tokens.holderCount(player));
        tokens.forgetTarget(other);
        assertEquals(-1, tokens.sinceLastGrant(other, 5));
    }

    @Test
    void familiesShareTheServerWideLimit() {
        TokenCoordinator shared = new TokenCoordinator(2, 0);
        TokenCoordinator mites = new TokenCoordinator(2, 0, shared);
        TokenCoordinator knights = new TokenCoordinator(2, 0, shared);
        UUID player = UUID.randomUUID();
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        UUID c = UUID.randomUUID();
        assertTrue(mites.tryAcquire(player, a, 0));
        assertTrue(knights.tryAcquire(player, b, 0));
        assertFalse(mites.tryAcquire(player, c, 0), "third attacker from any family is refused");
        knights.release(b);
        assertTrue(mites.tryAcquire(player, c, 0));
        mites.clear();
        assertEquals(0, shared.holderCount(player));
    }
}
