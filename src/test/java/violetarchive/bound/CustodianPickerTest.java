package violetarchive.bound;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class CustodianPickerTest {
    private final CustodianPicker picker = new CustodianPicker(2.5, 3, 3.5);

    @Test
    void outOfReachPicksNothing() {
        assertNull(picker.pick(4.0, 0, false, false, List.of(), 0.1));
        assertNull(picker.pick(10, 0, true, true, List.of(), 0.9));
    }

    @Test
    void closeInFrontMostlyBashes() {
        assertEquals(CustodianAttack.BASH, picker.pick(1.5, 10, false, false, List.of(), 0.2));
        assertEquals(CustodianAttack.SWEEP, picker.pick(1.5, 10, false, false, List.of(), 0.6));
        assertEquals(CustodianAttack.CLEAVE, picker.pick(1.5, 10, false, false, List.of(), 0.9));
    }

    @Test
    void sideOrCirclingGetsTheSweep() {
        assertEquals(CustodianAttack.SWEEP, picker.pick(2, 70, false, false, List.of(), 0.1));
        assertEquals(CustodianAttack.SWEEP, picker.pick(2, 5, true, false, List.of(), 0.1));
    }

    @Test
    void turtlingGetsTheCleave() {
        assertEquals(CustodianAttack.CLEAVE, picker.pick(2, 5, false, true, List.of(), 0.1));
        assertEquals(CustodianAttack.CLEAVE, picker.pick(3.3, 5, true, true, List.of(), 0.1));
    }

    @Test
    void onlyCleaveReachesFarthest() {
        assertEquals(CustodianAttack.CLEAVE, picker.pick(3.3, 5, false, false, List.of(), 0.1));
        assertEquals(CustodianAttack.CLEAVE, picker.pick(3.3, 70, true, false, List.of(), 0.1));
    }

    @Test
    void noAttackAThirdTimeInARow() {
        List<CustodianAttack> twoBashes = List.of(CustodianAttack.BASH, CustodianAttack.BASH);
        CustodianAttack next = picker.pick(1.5, 10, false, false, twoBashes, 0.2);
        assertNotEquals(CustodianAttack.BASH, next);
        assertEquals(CustodianAttack.SWEEP, next);
        List<CustodianAttack> twoCleaves = List.of(CustodianAttack.CLEAVE, CustodianAttack.CLEAVE);
        assertNull(picker.pick(3.3, 5, false, true, twoCleaves, 0.1), "only the cleave reaches, and it would repeat");
        List<CustodianAttack> mixed = List.of(CustodianAttack.BASH, CustodianAttack.SWEEP);
        assertEquals(CustodianAttack.BASH, picker.pick(1.5, 10, false, false, mixed, 0.2));
    }

    @Test
    void repeatRule() {
        assertTrue(CustodianPicker.wouldRepeatThrice(CustodianAttack.SWEEP,
                List.of(CustodianAttack.SWEEP, CustodianAttack.SWEEP)));
        assertTrue(!CustodianPicker.wouldRepeatThrice(CustodianAttack.SWEEP, List.of(CustodianAttack.SWEEP)));
    }

    @Test
    void onlyTheCleaveIsUnblockable() {
        assertTrue(CustodianAttack.BASH.blockable());
        assertTrue(CustodianAttack.SWEEP.blockable());
        assertTrue(!CustodianAttack.CLEAVE.blockable());
    }
}
