package violetarchive.bound;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class DecisionsTest {
    @Test
    void leash() {
        assertEquals(Leash.Decision.ENGAGE, Leash.decide(5, true, 10, 16));
        assertEquals(Leash.Decision.DROP_AND_RETURN, Leash.decide(17, true, 10, 16), "left the leash");
        assertEquals(Leash.Decision.DROP_AND_RETURN, Leash.decide(10, true, 21, 16), "target far outside");
        assertEquals(Leash.Decision.ENGAGE, Leash.decide(10, true, 19, 16), "target within slack");
        assertEquals(Leash.Decision.RETURN, Leash.decide(17, false, 0, 16));
        assertEquals(Leash.Decision.RETURN, Leash.decide(5, false, 0, 16));
        assertEquals(Leash.Decision.HOME, Leash.decide(1, false, 0, 16));
        assertFalse(Leash.shouldMend(599, 600));
        assertTrue(Leash.shouldMend(600, 600));
    }

    @Test
    void comboBranch() {
        assertEquals(ComboBranch.Next.RECOVER, ComboBranch.after(CustodianAttack.CLEAVE, false, 0));
        assertEquals(ComboBranch.Next.NEXT_CLEAVE, ComboBranch.after(CustodianAttack.CLEAVE, true, 0));
        assertEquals(ComboBranch.Next.WINDED, ComboBranch.after(CustodianAttack.CLEAVE, true, 1));
        assertEquals(ComboBranch.Next.RECOVER, ComboBranch.after(CustodianAttack.BASH, true, 0));
        assertEquals(ComboBranch.Next.RECOVER, ComboBranch.after(CustodianAttack.SWEEP, true, 0));
    }

    @Test
    void shieldRule() {
        assertEquals(ShieldRule.Outcome.BROKEN, ShieldRule.outcome(false, true, true), "cleave vs raised shield");
        assertEquals(ShieldRule.Outcome.BROKEN, ShieldRule.outcome(false, true, false));
        assertEquals(ShieldRule.Outcome.BLOCKED, ShieldRule.outcome(true, true, true));
        assertEquals(ShieldRule.Outcome.HIT, ShieldRule.outcome(true, true, false), "shield faces away");
        assertEquals(ShieldRule.Outcome.HIT, ShieldRule.outcome(false, false, false));
    }

    @Test
    void keepRange() {
        assertEquals(KeepRange.Move.RETREAT, KeepRange.decide(5, 8, 12, 0, 2));
        assertEquals(KeepRange.Move.HOLD, KeepRange.decide(5, 8, 12, 2, 2), "retreat budget spent");
        assertEquals(KeepRange.Move.APPROACH, KeepRange.decide(14, 8, 12, 0, 2));
        assertEquals(KeepRange.Move.HOLD, KeepRange.decide(10, 8, 12, 0, 2));
    }

    @Test
    void scribePicker() {
        assertNull(ScribePicker.pick(false, 9, 16, 0, true, true, true, List.of(), 0.1), "no sight, no spell");
        assertEquals(ScribeAttack.SUMMON, ScribePicker.pick(true, 9, 16, 0, true, true, true, List.of(), 0.1));
        assertEquals(ScribeAttack.BINDING, ScribePicker.pick(true, 9, 16, 2, true, true, true, List.of(), 0.1));
        assertEquals(ScribeAttack.BOLT, ScribePicker.pick(true, 9, 16, 2, true, true, true, List.of(), 0.9));
        assertEquals(ScribeAttack.BOLT, ScribePicker.pick(true, 20, 16, 2, true, true, true, List.of(), 0.1),
                "binding out of range");
        assertNull(ScribePicker.pick(true, 9, 16, 2, true, true, false, List.of(), 0.1), "no ranged token");
        assertEquals(ScribeAttack.BINDING, ScribePicker.pick(true, 9, 16, 2, false, true, true,
                List.of(ScribeAttack.BOLT, ScribeAttack.BOLT), 0.9), "after two bolts");
        assertEquals(ScribeAttack.BOLT, ScribePicker.pick(true, 9, 16, 1, false, true, true,
                List.of(ScribeAttack.BINDING, ScribeAttack.BINDING), 0.1), "no third binding");
    }
}
