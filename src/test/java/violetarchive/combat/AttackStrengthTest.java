package violetarchive.combat;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class AttackStrengthTest {
    @Test
    void swingOfThisTickWinsOverTheResetCooldown() {
        // the server already reset the cooldown (live ~0.02) when the damage event runs
        assertEquals(1.0f, AttackStrength.resolve(100, 1.0f, 100, 0.02f));
    }

    @Test
    void staleSwingIsIgnored() {
        assertEquals(0.7f, AttackStrength.resolve(99, 1.0f, 100, 0.7f));
    }
}
