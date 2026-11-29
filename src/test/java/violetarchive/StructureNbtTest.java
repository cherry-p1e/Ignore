package violetarchive;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import violetarchive.structure.ArchiveKind;

/** Checks the generated templates against the Buildings 2.1 layout (docs/parts/buildings.md). */
class StructureNbtTest {
    private static final String AIR = "minecraft:air";
    /** config.yml watcher.liftable. */
    private static final Set<String> LIFTABLE = Set.of(
            "minecraft:end_stone", "minecraft:end_stone_bricks", "minecraft:purpur_block",
            "minecraft:purpur_pillar", "minecraft:stone_bricks", "minecraft:cracked_stone_bricks",
            "minecraft:mossy_stone_bricks", "minecraft:cobblestone", "minecraft:calcite",
            "minecraft:amethyst_block");

    // Library template coordinates (tools/generate_pack.py).
    private static final List<Integer> WATCHER = List.of(31, 4, 16);
    private static final List<Integer> VAULT = List.of(2, 3, 16);
    private static final int ARENA_X0 = 20;
    private static final int ARENA_Z0 = 5;
    private static final int ARENA_SIDE = 23;
    private static final int FLOOR_Y = 2;
    /** Blocks with no place on an End island (overworld masonry, moss, nether growth, ocean). */
    private static final Set<String> OUT_OF_PLACE = Set.of(
            "minecraft:stone_bricks", "minecraft:cracked_stone_bricks", "minecraft:mossy_stone_bricks",
            "minecraft:cobblestone", "minecraft:mossy_cobblestone", "minecraft:moss_block",
            "minecraft:moss_carpet", "minecraft:cherry_log", "minecraft:stripped_cherry_log",
            "minecraft:cherry_leaves", "minecraft:warped_wart_block", "minecraft:nether_wart_block",
            "minecraft:prismarine", "minecraft:prismarine_bricks", "minecraft:dark_prismarine",
            "minecraft:sculk", "minecraft:vine");

    @Test
    void libraryMatchesTheRoomList() throws Exception {
        Map<String, Object> root = NbtStructures.read(bytes("/pack/data/violetarchive/structure/library.nbt"));
        assertEquals(5023, ((Number) root.get("DataVersion")).intValue());
        List<Integer> size = ints(root.get("size"));
        assertEquals(List.of(45, 30, 33), size);
        assertTrue(size.get(0) <= 48 && size.get(2) <= 48, "single jigsaw piece stays within 48");
        Set<String> ids = paletteIds(root);
        assertFalse(ids.stream().anyMatch(id -> id.contains("netherrack") || id.contains("netherite")));
        assertFalse(ids.stream().anyMatch(OUT_OF_PLACE::contains), "End palette only: " + ids);
        for (String required : List.of(
                "minecraft:end_stone_bricks",
                "minecraft:purpur_block",
                "minecraft:purpur_stairs",
                "minecraft:cobweb",
                "minecraft:chorus_plant",
                "minecraft:chorus_flower",
                "minecraft:end_stone",
                "minecraft:deepslate_tile_stairs",
                "minecraft:bookshelf",
                "minecraft:chiseled_bookshelf",
                "minecraft:amethyst_block",
                "minecraft:end_rod",
                "minecraft:lantern",
                "minecraft:purple_stained_glass",
                "minecraft:chest")) {
            assertTrue(ids.contains(required), required);
        }
        Map<List<Integer>, Block> blocks = index(root);
        Map<String, List<Integer>> tables = chests(blocks);
        assertEquals(Set.of("swords", "bows", "armor", "tools", "depths", "mending", "curses", "supplies", "vault"),
                tables.keySet());
        assertEquals(VAULT, tables.get("vault"));
        assertOnlySealMarker(blocks, VAULT, 1);

        // Lore lecterns.
        StringBuilder lore = new StringBuilder();
        assertEquals(Set.of("The Ledger", "The Vault", "The Watcher"), lecternTitles(blocks, lore));
        String text = lore.toString();
        for (String hint : List.of("violet groves", "its own key", "sings", "Strike it while it hangs",
                "gapes", "answers a blow", "Custodians at the door", "Scribe")) {
            assertTrue(text.contains(hint), hint);
        }

        // Entities: the Watcher on its dais, two Custodians at the vault door, a Scribe on the gallery.
        Entities entities = entities(root);
        assertEquals(List.of(WATCHER), entities.guards.get(1));
        assertEquals(1, entities.guards.size());
        assertEquals(Set.of(List.of(8, 3, 15), List.of(8, 3, 17)), Set.copyOf(entities.bound.get("custodian")));
        assertEquals(List.of(List.of(8, 7, 16)), entities.bound.get("scribe"));
        assertEquals("minecraft:deepslate_tiles", blocks.get(List.of(8, 6, 16)).id(), "scribe stands on the gallery");
        for (List<Integer> pos : entities.bound.get("custodian")) {
            assertTrue(Math.abs(pos.get(0) - VAULT.get(0)) <= 6, "custodian near the vault door " + pos);
            assertStandable(blocks, pos);
        }
        assertEquals("minecraft:purpur_pillar", blocks.get(List.of(31, 3, 16)).id(), "Watcher seat on the dais");

        // Arena: one floor level, open above, only the dais and the four cover pillars stand on it.
        Set<List<Integer>> pillars = new HashSet<>();
        int liftableTops = 0;
        for (int x = ARENA_X0; x < ARENA_X0 + ARENA_SIDE; x++) {
            for (int z = ARENA_Z0; z < ARENA_Z0 + ARENA_SIDE; z++) {
                Block floor = blocks.get(List.of(x, FLOOR_Y, z));
                assertNotNull(floor, "arena floor " + x + "," + z);
                assertFalse(AIR.equals(floor.id()), "arena floor hole " + x + "," + z);
                boolean dais = x >= 30 && x <= 32 && z >= 15 && z <= 17;
                for (int y = FLOOR_Y + 1; y < size.get(1); y++) {
                    Block cell = blocks.get(List.of(x, y, z));
                    assertNotNull(cell, "arena cell is explicit " + x + "," + y + "," + z);
                    if (AIR.equals(cell.id())) {
                        continue;
                    }
                    if (dais && y <= FLOOR_Y + 2) {
                        continue;
                    }
                    assertTrue(LIFTABLE.contains(cell.id()) && y <= FLOOR_Y + 4,
                            "arena obstruction " + cell.id() + " at " + x + "," + y + "," + z);
                    pillars.add(List.of(x, y, z));
                }
            }
        }
        assertEquals(4 * 4 * 4, pillars.size(), "four 2x2x4 cover pillars");
        for (List<Integer> cell : pillars) {
            List<Integer> above = List.of(cell.get(0), cell.get(1) + 1, cell.get(2));
            if (AIR.equals(blocks.get(above).id())) {
                int dx = cell.get(0) - WATCHER.get(0);
                int dy = cell.get(1) - WATCHER.get(1);
                int dz = cell.get(2) - WATCHER.get(2);
                int d2 = dx * dx + dy * dy + dz * dz;
                if (d2 >= 4 && d2 <= 36) {
                    liftableTops++;
                }
            }
        }
        assertTrue(liftableTops >= 4, "the Watcher can lift pillar tops (" + liftableTops + ")");
        int scars = 0;
        for (int x = 26; x <= 36; x++) {
            for (int z = 11; z <= 21; z++) {
                String id = blocks.get(List.of(x, FLOOR_Y, z)).id();
                if (id.equals("minecraft:end_stone") || id.equals("minecraft:amethyst_block")) {
                    scars++;
                }
            }
        }
        assertTrue(scars >= 8, "scars round the dais: " + scars);

        // Path: gate, hall door, vault door.
        for (List<Integer> pos : List.of(List.of(43, 3, 16), List.of(19, 3, 16), List.of(19, 4, 16),
                List.of(6, 3, 16), List.of(6, 4, 16))) {
            assertEquals(AIR, blocks.get(pos).id(), "path " + pos);
        }
        assertTrue(reach(blocks, List.of(12, 3, 16), at -> at.equals(List.of(9, 7, 16))),
                "the gallery stair is walkable");
        // Ruined west wing: chorus rooted in the broken floor, cobwebs west of the hall.
        assertTrue(blocks.entrySet().stream().anyMatch(e -> e.getKey().get(0) < 6
                && e.getValue().id().equals("minecraft:chorus_plant")));
        assertTrue(blocks.entrySet().stream().filter(e -> e.getKey().get(0) < 6
                && e.getValue().id().equals("minecraft:cobweb")).count() >= 4);

        // The proximity repair must still pair this vault with this Watcher.
        assertTrue(ArchiveKind.LIBRARY.pairRange() >= distance(VAULT, WATCHER) + 2,
                "pair range covers " + distance(VAULT, WATCHER));
    }

    @Test
    void towerIsAClimbOfThreeEncounters() throws Exception {
        Map<String, Object> root = NbtStructures.read(bytes("/pack/data/violetarchive/structure/tower.nbt"));
        assertEquals(5023, ((Number) root.get("DataVersion")).intValue());
        assertEquals(List.of(13, 31, 13), ints(root.get("size")));
        Map<List<Integer>, Block> blocks = index(root);
        assertFalse(blocks.values().stream().anyMatch(block -> block.id().contains("netherrack")));
        assertFalse(blocks.values().stream().anyMatch(block -> OUT_OF_PLACE.contains(block.id())), "End palette only");
        List<Integer> chest = List.of(3, 21, 9);
        List<Integer> sentry = List.of(6, 21, 6);
        Map<String, List<Integer>> tables = chests(blocks);
        assertEquals(Map.of("tower", chest, "mending", List.of(2, 9, 2)), tables);
        assertOnlySealMarker(blocks, chest, 2);
        assertEquals("minecraft:purpur_block", blocks.get(List.of(3, 24, 9)).id(), "canopy over the chest");
        assertEquals("minecraft:end_rod", blocks.get(List.of(3, 30, 9)).id(), "spire");
        assertEquals("minecraft:end_stone_bricks", blocks.get(List.of(6, 0, 6)).id(), "plinth");

        Entities entities = entities(root);
        assertEquals(Map.of(2, List.of(sentry)), entities.guards);
        assertEquals(Set.of(List.of(3, 3, 3), List.of(7, 15, 9)), Set.copyOf(entities.bound.get("custodian")));
        assertEquals(List.of(List.of(9, 15, 9)), entities.bound.get("scribe"));
        for (List<List<Integer>> group : entities.bound.values()) {
            for (List<Integer> pos : group) {
                assertStandable(blocks, pos);
            }
        }
        assertTrue(ArchiveKind.TOWER.pairRange() >= distance(chest, sentry) + 2);

        // Roof: 3-4 waist-high merlons (one block, open above).
        int merlonBlocks = 0;
        for (int x = 2; x <= 10; x++) {
            for (int z = 2; z <= 10; z++) {
                String id = blocks.get(List.of(x, 21, z)).id();
                if (id.equals("minecraft:end_stone_bricks")) {
                    merlonBlocks++;
                    assertEquals(AIR, blocks.get(List.of(x, 22, z)).id(), "merlon is waist high");
                }
            }
        }
        assertEquals(8, merlonBlocks, "four 2-block merlons");

        // Spiral stair: from the ground to the roof every step is reachable (rise of at most one)
        // and has two blocks of headroom.
        assertTrue(climbs(blocks, List.of(3, 3, 6), 21), "the roof is reachable on foot");
        long lanterns = blocks.values().stream().filter(block -> block.id().equals("minecraft:lantern")).count();
        long froglights = blocks.values().stream()
                .filter(block -> block.id().equals("minecraft:pearlescent_froglight")).count();
        assertTrue(lanterns >= 4 && froglights >= 20, "lit throughout");
    }

    /** Breadth-first walk over standable cells (feet + head air over a solid block). */
    private static boolean climbs(Map<List<Integer>, Block> blocks, List<Integer> start, int goalY) {
        return reach(blocks, start, at -> at.get(1) >= goalY);
    }

    private static boolean reach(Map<List<Integer>, Block> blocks, List<Integer> start,
                                 java.util.function.Predicate<List<Integer>> goal) {
        java.util.ArrayDeque<List<Integer>> queue = new java.util.ArrayDeque<>();
        Set<List<Integer>> seen = new HashSet<>();
        queue.add(start);
        seen.add(start);
        while (!queue.isEmpty()) {
            List<Integer> at = queue.poll();
            if (goal.test(at)) {
                return true;
            }
            int[][] steps = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
            for (int[] step : steps) {
                for (int dy = -3; dy <= 1; dy++) {
                    List<Integer> next = List.of(at.get(0) + step[0], at.get(1) + dy, at.get(2) + step[1]);
                    if (dy == 1) {
                        // Walking up only onto a stair (no jumps), with room for the head.
                        Block ground = blocks.get(List.of(next.get(0), next.get(1) - 1, next.get(2)));
                        if (ground == null || !ground.id().endsWith("_stairs")
                                || !isAir(blocks, List.of(at.get(0), at.get(1) + 2, at.get(2)))) {
                            continue;
                        }
                    }
                    if (standable(blocks, next) && seen.add(next)) {
                        queue.add(next);
                    }
                }
            }
        }
        return false;
    }

    private static boolean standable(Map<List<Integer>, Block> blocks, List<Integer> pos) {
        List<Integer> below = List.of(pos.get(0), pos.get(1) - 1, pos.get(2));
        List<Integer> head = List.of(pos.get(0), pos.get(1) + 1, pos.get(2));
        Block ground = blocks.get(below);
        return isAir(blocks, pos) && isAir(blocks, head) && ground != null && !AIR.equals(ground.id());
    }

    private static boolean isAir(Map<List<Integer>, Block> blocks, List<Integer> pos) {
        Block block = blocks.get(pos);
        return block != null && AIR.equals(block.id());
    }

    private static void assertStandable(Map<List<Integer>, Block> blocks, List<Integer> pos) {
        assertTrue(standable(blocks, pos), "room to stand at " + pos);
    }

    private static double distance(List<Integer> a, List<Integer> b) {
        double dx = a.get(0) - b.get(0);
        double dy = a.get(1) - b.get(1);
        double dz = a.get(2) - b.get(2);
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private static Map<String, List<Integer>> chests(Map<List<Integer>, Block> blocks) {
        Map<String, List<Integer>> tables = new HashMap<>();
        for (var entry : blocks.entrySet()) {
            if (!"minecraft:chest".equals(entry.getValue().id())) {
                continue;
            }
            String loot = (String) entry.getValue().nbt().get("LootTable");
            assertTrue(loot.startsWith("violetarchive:archive/"), loot);
            String name = loot.substring("violetarchive:archive/".length());
            assertNull(tables.put(name, entry.getKey()), "one chest per table: " + name);
            List<Integer> above = List.of(entry.getKey().get(0), entry.getKey().get(1) + 1, entry.getKey().get(2));
            assertEquals(AIR, blocks.get(above).id(), "air above the " + name + " chest");
        }
        return tables;
    }

    private static void assertOnlySealMarker(Map<List<Integer>, Block> blocks, List<Integer> chest, int slot) {
        for (var entry : blocks.entrySet()) {
            Object values = entry.getValue().nbt().get("PublicBukkitValues");
            if (entry.getKey().equals(chest)) {
                assertEquals(slot, ((Number) NbtStructures.compound(values).get("violetarchive:seal_slot")).intValue());
            } else {
                assertNull(values, "marker on " + entry.getKey());
            }
        }
    }

    private static Set<String> lecternTitles(Map<List<Integer>, Block> blocks, StringBuilder lore) {
        Set<String> titles = new HashSet<>();
        for (Block lectern : blocks.values()) {
            if (!"minecraft:lectern".equals(lectern.id()) || lectern.nbt().get("Book") == null) {
                continue;
            }
            Map<String, Object> book = NbtStructures.compound(lectern.nbt().get("Book"));
            Map<String, Object> content = NbtStructures.compound(NbtStructures.compound(book.get("components"))
                    .get("minecraft:written_book_content"));
            titles.add((String) content.get("title"));
            List<Object> pages = NbtStructures.list(content.get("pages"));
            assertTrue(pages.size() >= 2 && pages.size() <= 5, "pages of " + content.get("title"));
            for (Object page : pages) {
                assertTrue(((String) page).length() <= 200, "page too long: " + page);
                lore.append(page).append(' ');
            }
        }
        return titles;
    }

    private record Entities(Map<Integer, List<List<Integer>>> guards, Map<String, List<List<Integer>>> bound) {
    }

    private static Entities entities(Map<String, Object> root) {
        Map<Integer, List<List<Integer>>> guards = new HashMap<>();
        Map<String, List<List<Integer>>> bound = new HashMap<>();
        for (Object raw : NbtStructures.list(root.get("entities"))) {
            Map<String, Object> entity = NbtStructures.compound(raw);
            List<Integer> pos = ints(entity.get("blockPos"));
            Map<String, Object> nbt = NbtStructures.compound(entity.get("nbt"));
            Map<String, Object> values = NbtStructures.compound(nbt.get("BukkitValues"));
            assertEquals(1, ((Number) nbt.get("PersistenceRequired")).intValue(), "persistent " + nbt.get("id"));
            if ("minecraft:shulker".equals(nbt.get("id"))) {
                int slot = ((Number) values.get("violetarchive:guard_slot")).intValue();
                guards.computeIfAbsent(slot, key -> new ArrayList<>()).add(pos);
                continue;
            }
            Object enemy = values.get("violetarchive:enemy");
            assertTrue(enemy instanceof String, "enemy id is a string tag: " + enemy);
            String expectedType = switch ((String) enemy) {
                case "custodian" -> "minecraft:zombie";
                case "scribe" -> "minecraft:evoker";
                default -> throw new AssertionError("unknown enemy " + enemy);
            };
            assertEquals(expectedType, nbt.get("id"));
            assertEquals(0, ((Number) nbt.get("NoAI")).intValue());
            assertFalse(nbt.containsKey("equipment") || nbt.containsKey("HandItems") || nbt.containsKey("ArmorItems"),
                    "template Bound are undressed");
            assertEquals(1, values.size(), "only the enemy id in BukkitValues");
            bound.computeIfAbsent((String) enemy, key -> new ArrayList<>()).add(pos);
        }
        return new Entities(guards, bound);
    }

    private static Set<String> paletteIds(Map<String, Object> root) {
        Set<String> ids = new HashSet<>();
        for (Object entry : NbtStructures.list(root.get("palette"))) {
            ids.add((String) NbtStructures.compound(entry).get("id"));
        }
        return ids;
    }

    private static Map<List<Integer>, Block> index(Map<String, Object> root) {
        List<Object> palette = NbtStructures.list(root.get("palette"));
        Map<List<Integer>, Block> blocks = new HashMap<>();
        for (Object body : NbtStructures.list(root.get("blocks"))) {
            Map<String, Object> compound = NbtStructures.compound(body);
            List<Integer> pos = ints(compound.get("pos"));
            int state = ((Number) compound.get("state")).intValue();
            String id = (String) NbtStructures.compound(palette.get(state)).get("id");
            Object nbt = compound.get("nbt");
            blocks.put(pos, new Block(id, nbt == null ? Map.of() : NbtStructures.compound(nbt)));
        }
        return blocks;
    }

    private static List<Integer> ints(Object value) {
        List<Integer> numbers = new ArrayList<>();
        for (Object item : NbtStructures.list(value)) {
            numbers.add(((Number) item).intValue());
        }
        return numbers;
    }

    private static byte[] bytes(String resource) throws Exception {
        try (InputStream input = StructureNbtTest.class.getResourceAsStream(resource)) {
            if (input == null) {
                throw new IllegalStateException("missing " + resource);
            }
            return input.readAllBytes();
        }
    }

    private record Block(String id, Map<String, Object> nbt) {
    }
}
