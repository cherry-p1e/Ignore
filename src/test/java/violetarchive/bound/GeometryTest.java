package violetarchive.bound;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class GeometryTest {
    @Test
    void guardCoversFront100Degrees() {
        // yaw 0 faces +Z
        assertTrue(GuardArc.covers(0, 0, 2, 100));
        assertTrue(GuardArc.covers(0, Math.tan(Math.toRadians(49)) * 2, 2, 100));
        assertFalse(GuardArc.covers(0, Math.tan(Math.toRadians(51)) * 2, 2, 100));
        assertFalse(GuardArc.covers(0, 2, 0, 100), "side");
        assertFalse(GuardArc.covers(0, 0, -2, 100), "back");
        assertTrue(GuardArc.covers(0, 0, 0, 100), "on top");
        // yaw 90 faces -X
        assertTrue(GuardArc.covers(90, -2, 0.3, 100));
        assertFalse(GuardArc.covers(90, 2, 0, 100));
    }

    @Test
    void yawHelpers() {
        assertEquals(0, GuardArc.yawTowards(0, 1), 1e-6);
        assertEquals(-90, GuardArc.yawTowards(1, 0), 1e-6);
        assertEquals(90, GuardArc.yawTowards(-1, 0), 1e-6);
        assertEquals(20, GuardArc.yawDelta(170, -170), 1e-6);
        assertEquals(0, GuardArc.yawDelta(360, 0), 1e-6);
    }

    @Test
    void lineAndArcShapes() {
        assertTrue(HitShapes.inLine(0, 0, 3.4, 3.5, 1));
        assertTrue(HitShapes.inLine(0, 0.7, 2, 3.5, 1), "edge plus body margin");
        assertFalse(HitShapes.inLine(0, 1.0, 2, 3.5, 1), "one step aside");
        assertFalse(HitShapes.inLine(0, 0, 4.2, 3.5, 1), "too far");
        assertFalse(HitShapes.inLine(0, 0, -1, 3.5, 1), "behind");
        assertTrue(HitShapes.inArc(0, 1.5, 1.5, 3, 120), "45 degrees off");
        assertFalse(HitShapes.inArc(0, 2, -0.5, 3, 120), "beside and behind");
        assertFalse(HitShapes.inArc(0, 0, 3.5, 3, 120), "out of radius");
    }

    @Test
    void circlingIsNoticed() {
        CircleWatch watch = new CircleWatch(60);
        double bearing = 0;
        for (int i = 0; i < 10; i++) {
            watch.update(bearing);
        }
        assertFalse(watch.circling(), "standing still");
        for (int i = 0; i < 40; i++) {
            bearing += 5;
            watch.update(bearing);
        }
        assertTrue(watch.circling(), "5 deg per tick orbit");
        watch.reset();
        assertFalse(watch.circling());
    }
}
