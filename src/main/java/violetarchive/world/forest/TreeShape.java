package violetarchive.world.forest;

import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * One tree as an in-memory voxel map, in coordinates relative to its spot
 * (the ground block under the trunk's north-west column; the trunk starts at
 * y = 1). Pure geometry, built in the order that keeps a tree readable:
 * skeleton first (trunk, 2-4 primaries at staggered heights, binary splits,
 * every new limb at least two blocks clear of the others), then rasterising
 * (swept spheres for thick parts, 6-connected walks for one-block limbs),
 * then crown clumps at the limb tips, then cleanup (erode and fill on the
 * crown, flood fill from the base), and only then materials, which are
 * assigned per {@link Role} and never per block: structure, mass and a sparse
 * accent. Species differ by silhouette (umbrella, spire, young, dead, log).
 */
final class TreeShape {

    /** What a voxel is for; the grower turns each role into one block per species. */
    enum Role {
        /** Trunk, limbs and roots: one dark block per tree. */
        WOOD,
        /** Crown mass: one crystal block per tree. */
        CROWN,
        /** A few crown blocks on upward faces that stay budding amethyst (looks like the mass). */
        BUDDING,
        /** A light under the core of the biggest lobes. */
        LIGHT,
        /** A crystal cluster standing on the block below. */
        CLUSTER,
        /** An end rod standing on the block below. */
        ROD,
        /** Crystal prism of a spire (the spire's mass). */
        PRISM,
        /** The calcite ring where a spire breaks out of the ground. */
        BASE
    }

    /** One voxel: its role and, for wood, the axis it grows along (UP, EAST or SOUTH). */
    record Voxel(int x, int y, int z, Role role, ForestGrower.Face axis) {
    }

    /** A crown clump: centre and radii (for the light, shade and tests). */
    record Lobe(double x, double y, double z, double rx, double ry, double rz) {
    }

    /** The golden angle: limbs this far apart around a trunk never line up. */
    static final double GOLDEN = Math.PI * (3 - Math.sqrt(5));
    private static final int[][] N6 = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
    private static final long CLUSTER_SALT = 0x2545F4914F6CDD1DL;
    private static final long BUDDING_SALT = 0x5BE0CD19137E2179L;
    private static final long EDGE_SALT = 0x1F83D9ABFB41BD6BL;

    private final Map<Integer, Voxel> voxels = new LinkedHashMap<>();
    /** Skeleton segments {x0, y0, z0, x1, y1, z1, parent} for the clearance rule. */
    private final List<double[]> limbs = new ArrayList<>();
    private final List<double[]> tips = new ArrayList<>();
    final List<Lobe> lobes = new ArrayList<>();

    private static int key(int x, int y, int z) {
        return ((x + 512) << 20) | ((y + 512) << 10) | (z + 512);
    }

    Iterable<Voxel> voxels() {
        return voxels.values();
    }

    int size() {
        return voxels.size();
    }

    Voxel at(int x, int y, int z) {
        return voxels.get(key(x, y, z));
    }

    boolean has(int x, int y, int z) {
        return voxels.containsKey(key(x, y, z));
    }

    /** Sets a voxel unless one is there; wood may replace crown so limbs stay whole. */
    void put(int x, int y, int z, Role role, ForestGrower.Face axis) {
        Voxel old = voxels.get(key(x, y, z));
        if (old == null || (old.role() == Role.CROWN && role == Role.WOOD)) {
            voxels.put(key(x, y, z), new Voxel(x, y, z, role, axis));
        }
    }

    private void force(int x, int y, int z, Role role) {
        voxels.put(key(x, y, z), new Voxel(x, y, z, role, ForestGrower.Face.UP));
    }

    private void remove(int x, int y, int z) {
        voxels.remove(key(x, y, z));
    }

    // ------------------------------------------------------------ rasterising

    /**
     * A 6-connected walk from cell {@code a} to cell {@code b}: each step
     * moves along the axis with the largest remaining distance (the cherry
     * rule), so limbs never hang on edge contacts.
     */
    private void walk(double[] a, double[] b) {
        int x = (int) Math.floor(a[0]);
        int y = (int) Math.floor(a[1]);
        int z = (int) Math.floor(a[2]);
        int tx = (int) Math.floor(b[0]);
        int ty = (int) Math.floor(b[1]);
        int tz = (int) Math.floor(b[2]);
        put(x, y, z, Role.WOOD, ForestGrower.Face.UP);
        while (x != tx || y != ty || z != tz) {
            int dx = tx - x;
            int dy = ty - y;
            int dz = tz - z;
            ForestGrower.Face axis;
            if (Math.abs(dx) >= Math.abs(dy) && Math.abs(dx) >= Math.abs(dz)) {
                x += Integer.signum(dx);
                axis = ForestGrower.Face.EAST;
            } else if (Math.abs(dz) >= Math.abs(dy)) {
                z += Integer.signum(dz);
                axis = ForestGrower.Face.SOUTH;
            } else {
                y += Integer.signum(dy);
                axis = ForestGrower.Face.UP;
            }
            put(x, y, z, Role.WOOD, axis);
        }
    }

    /** A one-block limb along the true line from a to b, sampled every half block and walked 6-connected. */
    void line(double[] a, double[] b) {
        int n = Math.max(1, (int) Math.ceil(dist(a, b) * 2));
        double[] prev = a;
        for (int k = 1; k <= n; k++) {
            double[] p = lerp(a, b, k / (double) n);
            walk(prev, p);
            prev = p;
        }
    }

    /** A thick part: every cell whose centre lies within r(t) of the segment, r from r0 to r1. */
    void thick(double[] a, double[] b, double r0, double r1) {
        double r = Math.max(r0, r1);
        int[] lo = new int[3];
        int[] hi = new int[3];
        for (int i = 0; i < 3; i++) {
            lo[i] = (int) Math.floor(Math.min(a[i], b[i]) - r);
            hi[i] = (int) Math.floor(Math.max(a[i], b[i]) + r);
        }
        double ax = Math.abs(b[0] - a[0]);
        double ay = Math.abs(b[1] - a[1]);
        double az = Math.abs(b[2] - a[2]);
        ForestGrower.Face axis = ay >= ax && ay >= az ? ForestGrower.Face.UP
                : ax >= az ? ForestGrower.Face.EAST : ForestGrower.Face.SOUTH;
        double[] c = new double[3];
        for (int x = lo[0]; x <= hi[0]; x++) {
            for (int y = lo[1]; y <= hi[1]; y++) {
                for (int z = lo[2]; z <= hi[2]; z++) {
                    c[0] = x + 0.5;
                    c[1] = y + 0.5;
                    c[2] = z + 0.5;
                    double t = along(c, a, b);
                    if (dist(c, lerp(a, b, t)) <= r0 + (r1 - r0) * t) {
                        put(x, y, z, Role.WOOD, axis);
                    }
                }
            }
        }
    }

    /**
     * A crown clump: an ellipsoid with a flatter underside, its boundary
     * wobbled by low-frequency noise (scale 6) only, and a third of the cells
     * near the shell dropped so the outline is lumpy, never a sphere.
     */
    void clump(double cx, double cy, double cz, double rx, double ry, double rz, long seed) {
        lobes.add(new Lobe(cx, cy, cz, rx, ry, rz));
        for (int x = (int) Math.floor(cx - rx - 1); x <= (int) Math.floor(cx + rx + 1); x++) {
            for (int y = (int) Math.floor(cy - ry - 1); y <= (int) Math.floor(cy + ry + 1); y++) {
                for (int z = (int) Math.floor(cz - rz - 1); z <= (int) Math.floor(cz + rz + 1); z++) {
                    double dy = y + 0.5 - cy;
                    double ny = dy / (dy >= 0 ? ry : ry * 0.7);
                    double nx = (x + 0.5 - cx) / rx;
                    double nz = (z + 0.5 - cz) / rz;
                    double d = nx * nx + ny * ny + nz * nz;
                    double n = ForestGrower.noise3(seed, x / 6.0, y / 6.0, z / 6.0) - 0.5;
                    if (d > 1 + 0.4 * n) {
                        continue;
                    }
                    if (d > 0.85 && ForestGrower.hash(seed ^ EDGE_SALT, x, y, z) < 0.3) {
                        continue;
                    }
                    put(x, y, z, Role.CROWN, ForestGrower.Face.UP);
                }
            }
        }
    }

    // --------------------------------------------------------------- cleanup

    /**
     * Crown cleanup, then connectivity: crown cells with five or more open
     * faces are removed (specks, spikes), open cells with four or more crown
     * faces are filled (pits); then everything not connected (26-way) to
     * the base is dropped, so no part of the tree floats.
     */
    void cleanup() {
        List<Voxel> loose = new ArrayList<>();
        for (Voxel v : voxels.values()) {
            if (v.role() == Role.CROWN && openFaces(v.x(), v.y(), v.z()) >= 5) {
                loose.add(v);
            }
        }
        for (Voxel v : loose) {
            remove(v.x(), v.y(), v.z());
        }
        Map<Integer, int[]> holes = new HashMap<>();
        for (Voxel v : voxels.values()) {
            if (v.role() != Role.CROWN) {
                continue;
            }
            for (int[] d : N6) {
                int x = v.x() + d[0];
                int y = v.y() + d[1];
                int z = v.z() + d[2];
                if (!has(x, y, z)) {
                    holes.computeIfAbsent(key(x, y, z), k -> new int[] {x, y, z, 0})[3]++;
                }
            }
        }
        for (int[] h : holes.values()) {
            if (h[3] >= 4) {
                put(h[0], h[1], h[2], Role.CROWN, ForestGrower.Face.UP);
            }
        }
        connect();
    }

    private int openFaces(int x, int y, int z) {
        int open = 0;
        for (int[] d : N6) {
            if (!has(x + d[0], y + d[1], z + d[2])) {
                open++;
            }
        }
        return open;
    }

    /** Keeps only what is connected (26-way) to the lowest two layers. */
    void connect() {
        ArrayDeque<Voxel> queue = new ArrayDeque<>();
        java.util.Set<Integer> seen = new java.util.HashSet<>();
        for (Voxel v : voxels.values()) {
            if (v.y() <= 1) {
                seen.add(key(v.x(), v.y(), v.z()));
                queue.add(v);
            }
        }
        while (!queue.isEmpty()) {
            Voxel v = queue.poll();
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        int k = key(v.x() + dx, v.y() + dy, v.z() + dz);
                        Voxel next = voxels.get(k);
                        if (next != null && seen.add(k)) {
                            queue.add(next);
                        }
                    }
                }
            }
        }
        voxels.keySet().retainAll(seen);
    }

    // --------------------------------------------------------------- accents

    /**
     * Accents by rule, at most about 5 % of the crown's top faces: clusters
     * on the highest top faces, at least four blocks apart; up to three
     * budding amethyst on lower top faces (same look as the mass, so they
     * do not count as a material); and, with {@code lights}, one light at
     * the underside of the two biggest lobes, seen from below.
     */
    void accents(long seed, boolean lights) {
        List<Voxel> tops = new ArrayList<>();
        for (Voxel v : voxels.values()) {
            if (v.role() == Role.CROWN && !has(v.x(), v.y() + 1, v.z())) {
                tops.add(v);
            }
        }
        tops.sort((a, b) -> a.y() != b.y() ? Integer.compare(b.y(), a.y())
                : Double.compare(ForestGrower.hash(seed, a.x(), a.y(), a.z()),
                        ForestGrower.hash(seed, b.x(), b.y(), b.z())));
        int limit = Math.max(1, tops.size() / 20);
        List<Voxel> placed = new ArrayList<>();
        for (Voxel v : tops) {
            if (placed.size() >= limit) {
                break;
            }
            boolean near = false;
            for (Voxel q : placed) {
                if (Math.abs(v.x() - q.x()) + Math.abs(v.y() - q.y()) + Math.abs(v.z() - q.z()) < 4) {
                    near = true;
                    break;
                }
            }
            if (near || ForestGrower.hash(seed ^ CLUSTER_SALT, v.x(), v.y(), v.z()) < 0.5) {
                continue;
            }
            placed.add(v);
            force(v.x(), v.y() + 1, v.z(), Role.CLUSTER);
        }
        int budding = 0;
        for (int i = tops.size() / 3; i < tops.size() && budding < 3; i++) {
            Voxel v = tops.get(i);
            if (ForestGrower.hash(seed ^ BUDDING_SALT, v.x(), v.y(), v.z()) < 0.08) {
                force(v.x(), v.y(), v.z(), Role.BUDDING);
                budding++;
            }
        }
        if (!lights) {
            return;
        }
        List<Lobe> biggest = new ArrayList<>(lobes);
        biggest.sort((a, b) -> Double.compare(b.rx(), a.rx()));
        for (int i = 0; i < Math.min(2, biggest.size()); i++) {
            Lobe lobe = biggest.get(i);
            int x = (int) Math.floor(lobe.x());
            int z = (int) Math.floor(lobe.z());
            for (int y = (int) Math.floor(lobe.y() - lobe.ry()); y <= (int) Math.floor(lobe.y()); y++) {
                Voxel v = at(x, y, z);
                if (v != null && v.role() == Role.CROWN && !has(x, y - 1, z)) {
                    force(x, y, z, Role.LIGHT);
                    break;
                }
            }
        }
    }

    // -------------------------------------------------------------- skeleton

    /**
     * True if the limb a to b keeps at least {@code gap} blocks from every
     * limb but its parent. Its first gap + 1 blocks (the junction it shares
     * with its siblings) are not checked.
     */
    private boolean clear(double[] a, double[] b, int parent, double gap) {
        double length = dist(a, b);
        double skip = Math.min(0.6, (gap + 1) / Math.max(length, 1e-6));
        for (int i = 0; i < limbs.size(); i++) {
            if (i == parent) {
                continue;
            }
            double[] l = limbs.get(i);
            double[] c0 = {l[0], l[1], l[2]};
            double[] c1 = {l[3], l[4], l[5]};
            for (int k = 0; k <= 10; k++) {
                double[] p = lerp(a, b, skip + (1 - skip) * k / 10.0);
                if (dist(p, lerp(c0, c1, along(p, c0, c1))) < gap) {
                    return false;
                }
            }
        }
        return true;
    }

    private int limb(double[] a, double[] b, int parent) {
        limbs.add(new double[] {a[0], a[1], a[2], b[0], b[1], b[2], parent});
        return limbs.size() - 1;
    }

    private static double[] toward(double[] s, double yaw, double pitch, double length) {
        return new double[] {
            s[0] + Math.cos(yaw) * Math.cos(pitch) * length,
            s[1] + Math.sin(pitch) * length,
            s[2] + Math.sin(yaw) * Math.cos(pitch) * length};
    }

    private static double range(Random r, double lo, double hi) {
        return lo + (hi - lo) * r.nextDouble();
    }

    // --------------------------------------------------------------- species

    /**
     * Broad crystal tree, an umbrella: a 2x2 trunk with a flared foot and 3-4
     * short roots diving into the ground, a slight lean, a bole of about half
     * the height, 2-4 primaries (heroes 4) at staggered heights a golden
     * angle apart, pitched 25-55 degrees, each ending in a binary split into
     * two shorter children 30-48 degrees apart; a leader carries the top lobe.
     * One flattened clump (radius about 3.6, heroes 3.9) sits on every tip,
     * so the crown reads as 2-4 lobes with sky between them. 15-21 high.
     */
    static TreeShape broad(Random r, boolean hero, double scale) {
        TreeShape t = new TreeShape();
        double h = ((hero ? 17 + r.nextInt(2) : 12 + r.nextInt(5))) * scale;
        double leanAngle = range(r, 0, Math.PI * 2);
        double lean = range(r, 0.05, 0.12);
        double lx = Math.cos(leanAngle) * lean;
        double lz = Math.sin(leanAngle) * lean;
        double bole = h * range(r, 0.5, 0.58);
        double top = bole + 1.5;
        t.thick(centre(1.0, lx, lz, 0.5, 2), centre(1.0, lx, lz, top, 2), 1.05, 0.95);
        t.thick(centre(1.0, lx, lz, 0.5, 2), centre(1.0, lx, lz, 2.2, 2), 1.75, 1.0);
        int trunk = t.limb(centre(1.0, lx, lz, 1, 2), centre(1.0, lx, lz, top, 2), -1);
        int roots = 3 + r.nextInt(2);
        double rootTurn = range(r, 0, Math.PI * 2);
        for (int k = 0; k < roots; k++) {
            double a = rootTurn + k * Math.PI * 2 / roots + range(r, -0.4, 0.4);
            double length = range(r, 2.5, 4.0) * Math.max(0.8, scale);
            t.line(new double[] {1 + Math.cos(a), 1.6, 1 + Math.sin(a)},
                    new double[] {1 + Math.cos(a) * (1 + length), 0.4, 1 + Math.sin(a) * (1 + length)});
        }
        int n = hero ? 4 : 3;
        if (!hero && r.nextDouble() < 0.25) {
            n = r.nextBoolean() ? 2 : 4;
        }
        double turn = range(r, 0, Math.PI * 2);
        double[] heights = new double[n];
        for (int k = 0; k < n; k++) {
            heights[k] = bole * range(r, 0, 0.08) + h * (0.42 + 0.2 * k / Math.max(1, n - 1));
        }
        java.util.Arrays.sort(heights);
        for (int k = 0; k < n; k++) {
            double up = k / (double) Math.max(1, n - 1);
            double yaw = turn + k * GOLDEN + range(r, -0.3, 0.3);
            double pitch = Math.toRadians(range(r, 25, 45) + 10 * up);
            double length = Math.min(7.5 * scale, h * range(r, 0.36, 0.46)) * (1.1 - 0.25 * up);
            double[] s = centre(1.0, lx, lz, heights[k], 2);
            double[] e = null;
            for (int attempt = 0; attempt < 6; attempt++) {
                double[] tryEnd = toward(s, yaw, pitch, length);
                if (t.clear(s, tryEnd, trunk, 2.5)) {
                    e = tryEnd;
                    break;
                }
                yaw += 0.5;
            }
            if (e == null) {
                continue;
            }
            int primary = t.limb(s, e, trunk);
            t.thick(s, e, 0.95, 0.5);
            t.line(s, e);
            for (int side = -1; side <= 1; side += 2) {
                double childYaw = yaw + side * Math.toRadians(range(r, 30, 48));
                double childPitch = pitch + Math.toRadians(range(r, 0, 15));
                double[] ce = toward(e, childYaw, childPitch, length * range(r, 0.45, 0.6));
                if (!t.clear(e, ce, primary, 1.5)) {
                    continue;
                }
                t.limb(e, ce, primary);
                t.line(e, ce);
                t.tips.add(ce);
            }
        }
        double[] lead = centre(1.0, lx, lz, top + h * 0.18, 2);
        t.line(centre(1.0, lx, lz, top, 2), lead);
        t.limb(centre(1.0, lx, lz, top, 2), lead, trunk);
        t.tips.add(lead);
        long lumps = r.nextLong();
        double big = (hero ? 3.9 : 3.6) * Math.max(0.85, scale);
        for (int i = 0; i < t.tips.size(); i++) {
            double[] tip = t.tips.get(i);
            double rx = big * range(r, 0.85, 1.15);
            double ry = rx * range(r, 0.62, 0.75);
            t.clump(tip[0], tip[1] + 1.0, tip[2], rx, ry, rx * range(r, 0.85, 1.1), lumps + i);
        }
        t.cleanup();
        t.accents(lumps, true);
        return t;
    }

    /** Young tree: a one-block trunk 9-12 high with a slight lean, two limbs and a leader, three small lobes. */
    static TreeShape young(Random r, double scale) {
        TreeShape t = new TreeShape();
        double h = (9 + r.nextInt(4)) * scale;
        double a = range(r, 0, Math.PI * 2);
        double lx = Math.cos(a) * 0.1;
        double lz = Math.sin(a) * 0.1;
        double bole = h * range(r, 0.5, 0.6);
        t.line(centre(0.5, lx, lz, 0.5, 1), centre(0.5, lx, lz, bole + 1, 1));
        int trunk = t.limb(centre(0.5, lx, lz, 1, 1), centre(0.5, lx, lz, bole + 1, 1), -1);
        double turn = range(r, 0, Math.PI * 2);
        for (int k = 0; k < 2; k++) {
            double y0 = bole * (0.75 + 0.2 * k);
            double yaw = turn + k * GOLDEN * 1.3;
            double pitch = Math.toRadians(range(r, 30, 45));
            double length = h * range(r, 0.3, 0.38);
            double[] s = centre(0.5, lx, lz, y0, 1);
            double[] e = toward(s, yaw, pitch, length);
            if (!t.clear(s, e, trunk, 2.0)) {
                continue;
            }
            t.limb(s, e, trunk);
            t.line(s, e);
            t.tips.add(e);
        }
        double[] lead = centre(0.5, lx, lz, bole + h * 0.2, 1);
        t.line(centre(0.5, lx, lz, bole + 1, 1), lead);
        t.tips.add(lead);
        long lumps = r.nextLong();
        for (int i = 0; i < t.tips.size(); i++) {
            double[] tip = t.tips.get(i);
            double rx = range(r, 2.1, 2.6) * Math.max(0.85, scale);
            t.clump(tip[0], tip[1] + 0.8, tip[2], rx, rx * 0.65, rx, lumps + i);
        }
        t.cleanup();
        t.accents(lumps, false);
        return t;
    }

    /**
     * Dead tree: a bare trunk 9-14 high (2x2 below 60 % from 12 high), 2-3
     * bare limbs at staggered heights, the longer ones forking once; a
     * cluster or an end rod on each limb tip.
     */
    static TreeShape dead(Random r, double scale) {
        TreeShape t = new TreeShape();
        double h = (9 + r.nextInt(6)) * scale;
        boolean wide = h >= 12;
        double a = range(r, 0, Math.PI * 2);
        double lx = Math.cos(a) * 0.12;
        double lz = Math.sin(a) * 0.12;
        double c = wide ? 1.0 : 0.5;
        if (wide) {
            t.thick(centre(c, lx, lz, 0.5, 2), centre(c, lx, lz, h * 0.6, 2), 1.05, 0.95);
            t.line(centre(c, lx, lz, h * 0.6, 2), centre(c, lx, lz, h, 2));
        } else {
            t.line(centre(c, lx, lz, 0.5, 2), centre(c, lx, lz, h, 2));
        }
        int trunk = t.limb(centre(c, lx, lz, 1, 2), centre(c, lx, lz, h, 2), -1);
        double turn = range(r, 0, Math.PI * 2);
        int n = wide ? 3 : 2;
        List<double[]> ends = new ArrayList<>();
        for (int k = 0; k < n; k++) {
            double y0 = h * (0.45 + 0.3 * k / Math.max(1, n - 1)) + range(r, -0.5, 0.5);
            double yaw = turn + k * GOLDEN;
            double pitch = Math.toRadians(range(r, 30, 50));
            double length = h * range(r, 0.25, 0.35);
            double[] s = centre(c, lx, lz, y0, 2);
            double[] e = toward(s, yaw, pitch, length);
            boolean fork = r.nextBoolean();
            if (!t.clear(s, e, trunk, 2.0)) {
                continue;
            }
            int limb = t.limb(s, e, trunk);
            t.line(s, e);
            if (length > 3.5) {
                double forkYaw = yaw + (fork ? 1 : -1) * Math.toRadians(40);
                double[] ce = {e[0] + Math.cos(forkYaw) * length * 0.4, e[1] + length * 0.3,
                    e[2] + Math.sin(forkYaw) * length * 0.4};
                if (t.clear(e, ce, limb, 1.5)) {
                    t.line(e, ce);
                    e = ce;
                }
            }
            ends.add(e);
        }
        t.connect();
        for (int k = 0; k < ends.size(); k++) {
            double[] e = ends.get(k);
            int x = (int) Math.floor(e[0]);
            int y = (int) Math.floor(e[1]);
            int z = (int) Math.floor(e[2]);
            if (t.has(x, y, z) && !t.has(x, y + 1, z)) {
                t.force(x, y + 1, z, k % 2 == 1 ? Role.ROD : Role.CLUSTER);
            }
        }
        return t;
    }

    /** Fallen log: a broken stump and the log lying beside it (2x2 from 10 long), clusters every four blocks on top. */
    static TreeShape fallen(Random r, double scale) {
        TreeShape t = new TreeShape();
        int length = Math.max(4, (int) Math.round((7 + r.nextInt(6)) * scale));
        boolean thick = length >= 10;
        int w = thick ? 2 : 1;
        for (int y = 1; y <= (thick ? 3 : 2); y++) {
            for (int dx = 0; dx < w; dx++) {
                for (int dz = 0; dz < w; dz++) {
                    if (!(y == 3 && dx + dz == 2)) {
                        t.put(dx, y, dz, Role.WOOD, ForestGrower.Face.UP);
                    }
                }
            }
        }
        int start = thick ? 3 : 2;
        for (int k = 0; k < length; k++) {
            for (int dz = 0; dz < w; dz++) {
                for (int dy = 0; dy < (thick && k < length - 1 ? 2 : 1); dy++) {
                    t.put(start + k, 1 + dy, dz, Role.WOOD, ForestGrower.Face.EAST);
                }
            }
        }
        int top = thick ? 2 : 1;
        for (int k = 1; k < length; k += 4) {
            t.force(start + k, top + 1, 0, Role.CLUSTER);
        }
        return t;
    }

    /**
     * Crystal spire: one faceted prism (octagonal section, radius 1.5-2.2,
     * constant to 68 % of its length, then a pointed termination) tilted
     * 3-9 degrees, 14-22 high (heroes 23-26), with a radial fan of 2-4
     * satellite prisms leaning 14-28 degrees away from it, a cluster on every
     * tip and a calcite ring where it breaks out of the ground.
     */
    static TreeShape spire(Random r, boolean hero, double scale) {
        TreeShape t = new TreeShape();
        double h = (hero ? 23 + r.nextInt(4) : 15 + r.nextInt(8)) * scale;
        double r0 = h >= 20 ? 2.2 : h >= 16 ? 1.8 : 1.5;
        double tilt = Math.toRadians(range(r, 3, 9));
        double yaw = range(r, 0, Math.PI * 2);
        int[] tip = t.prism(0.5, 0.5, yaw, tilt, h, r0);
        t.force(tip[0], tip[1] + 1, tip[2], Role.CLUSTER);
        int satellites = h >= 16 ? 2 + r.nextInt(3) : 2;
        double turn = range(r, 0, Math.PI * 2);
        for (int k = 0; k < satellites; k++) {
            double a = turn + k * Math.PI * 2 / satellites + range(r, -0.4, 0.4);
            double length = h * range(r, 0.4, 0.65);
            double lean = Math.toRadians(range(r, 14, 28));
            int[] end = t.prism(0.5 + Math.cos(a) * (r0 + 0.6), 0.5 + Math.sin(a) * (r0 + 0.6), a, lean, length,
                    Math.max(1.1, r0 * 0.6));
            if (!t.has(end[0], end[1] + 1, end[2])) {
                t.force(end[0], end[1] + 1, end[2], Role.CLUSTER);
            }
        }
        List<Voxel> foot = new ArrayList<>();
        for (Voxel v : t.voxels.values()) {
            if (v.role() == Role.PRISM && v.y() <= 2) {
                foot.add(v);
            }
        }
        for (Voxel v : foot) {
            boolean outside = v.y() == 1;
            for (int[] d : N6) {
                if (d[1] == 0 && !t.has(v.x() + d[0], v.y(), v.z() + d[2])) {
                    outside = true;
                }
            }
            if (outside) {
                t.force(v.x(), v.y(), v.z(), Role.BASE);
            }
        }
        long ring = r.nextLong();
        List<int[]> around = new ArrayList<>();
        for (Voxel v : t.voxels.values()) {
            if (v.y() == 1) {
                for (int[] d : N6) {
                    if (d[1] == 0 && !t.has(v.x() + d[0], 1, v.z() + d[2])
                            && ForestGrower.hash(ring, v.x() + d[0], 1, v.z() + d[2]) < 0.5) {
                        around.add(new int[] {v.x() + d[0], v.z() + d[2]});
                    }
                }
            }
        }
        for (int[] p : around) {
            t.put(p[0], 1, p[1], Role.BASE, ForestGrower.Face.UP);
        }
        int budding = 0;
        for (Voxel v : new ArrayList<>(t.voxels.values())) {
            if (budding < 2 && v.role() == Role.PRISM && v.y() > h * 0.4 && !t.has(v.x(), v.y() + 1, v.z())
                    && ForestGrower.hash(ring ^ BUDDING_SALT, v.x(), v.y(), v.z()) < 0.3) {
                t.force(v.x(), v.y(), v.z(), Role.BUDDING);
                budding++;
            }
        }
        return t;
    }

    /**
     * One prism from (bx, 0, bz) along a direction {@code tilt} off vertical
     * towards {@code yaw}. Cells at or under the ground are skipped.
     * @return its highest cell (the tip)
     */
    private int[] prism(double bx, double bz, double yaw, double tilt, double length, double r0) {
        double ux = Math.cos(yaw) * Math.sin(tilt);
        double uy = Math.cos(tilt);
        double uz = Math.sin(yaw) * Math.sin(tilt);
        double tx = bx + ux * length;
        double ty = uy * length;
        double tz = bz + uz * length;
        int[] best = null;
        double bestOff = 0;
        for (int x = (int) Math.floor(Math.min(bx, tx) - r0 - 1); x <= (int) Math.floor(Math.max(bx, tx) + r0 + 1); x++) {
            for (int y = 1; y <= (int) Math.floor(ty + r0 + 1); y++) {
                for (int z = (int) Math.floor(Math.min(bz, tz) - r0 - 1); z <= (int) Math.floor(Math.max(bz, tz) + r0 + 1); z++) {
                    double px = x + 0.5 - bx;
                    double py = y + 0.5;
                    double pz = z + 0.5 - bz;
                    double s = px * ux + py * uy + pz * uz;
                    if (s < -2 || s > length) {
                        continue;
                    }
                    double f = Math.max(0, s / length);
                    double rad = f < 0.68 ? r0 * (1 - 0.15 * f) : r0 * 0.85 * (1 - f) / 0.32;
                    double qa = Math.abs(px - s * ux);
                    double qb = Math.abs(pz - s * uz);
                    if (Math.max(Math.max(qa, qb), (qa + qb) / 1.3) > rad + 0.15) {
                        continue;
                    }
                    put(x, y, z, Role.PRISM, ForestGrower.Face.UP);
                    double off = qa + qb;
                    if (best == null || y > best[1] || (y == best[1] && off < bestOff)) {
                        best = new int[] {x, y, z};
                        bestOff = off;
                    }
                }
            }
        }
        return best == null ? new int[] {0, 1, 0} : best;
    }

    // ------------------------------------------------------------------ math

    /** Trunk centre at height y: {@code c} is 1.0 for a 2x2 trunk, 0.5 for one block; lean starts at {@code from}. */
    private static double[] centre(double c, double lx, double lz, double y, double from) {
        double up = Math.max(0, y - from);
        return new double[] {c + lx * up, y, c + lz * up};
    }

    private static double dist(double[] a, double[] b) {
        double dx = a[0] - b[0];
        double dy = a[1] - b[1];
        double dz = a[2] - b[2];
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private static double[] lerp(double[] a, double[] b, double t) {
        return new double[] {a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t, a[2] + (b[2] - a[2]) * t};
    }

    /** Where along a to b (0..1) the point nearest to p lies. */
    private static double along(double[] p, double[] a, double[] b) {
        double abx = b[0] - a[0];
        double aby = b[1] - a[1];
        double abz = b[2] - a[2];
        double l2 = abx * abx + aby * aby + abz * abz;
        if (l2 == 0) {
            return 0;
        }
        double t = ((p[0] - a[0]) * abx + (p[1] - a[1]) * aby + (p[2] - a[2]) * abz) / l2;
        return Math.max(0, Math.min(1, t));
    }
}
