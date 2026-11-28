package violetarchive.structure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ArmingLogicTest {
    private static final UUID WORLD = UUID.fromString("00000000-0000-0000-0000-000000000001");

    @Test
    void everyChunkOfOneStructureAgreesOnTheLock() {
        int spacing = GenerationArming.SPACING;
        int free = spacing - GenerationArming.SEPARATION;
        int reach = GenerationArming.REACH;
        for (int cell = -3; cell <= 3; cell++) {
            for (int offset = 0; offset < free; offset++) {
                int start = cell * spacing + offset;
                UUID lock = GenerationArming.instanceLock(WORLD, ArchiveKind.LIBRARY, start, start);
                for (int dx = -reach; dx <= reach; dx++) {
                    assertEquals(lock, GenerationArming.instanceLock(WORLD, ArchiveKind.LIBRARY, start + dx, start - dx),
                            "start " + start + " dx " + dx);
                }
                // The next cell's building gets a different lock.
                assertNotEquals(lock, GenerationArming.instanceLock(WORLD, ArchiveKind.LIBRARY, start + spacing, start));
            }
        }
        assertNotEquals(GenerationArming.instanceLock(WORLD, ArchiveKind.LIBRARY, 3, 3),
                GenerationArming.instanceLock(WORLD, ArchiveKind.TOWER, 3, 3));
        assertNotEquals(GenerationArming.instanceLock(WORLD, ArchiveKind.LIBRARY, 3, 3),
                GenerationArming.instanceLock(UUID.randomUUID(), ArchiveKind.LIBRARY, 3, 3));
    }

    @Test
    void cellGridMatchesTheStructureSet() throws Exception {
        String set;
        try (InputStream in = ArmingLogicTest.class.getResourceAsStream(
                "/pack/data/violetarchive/worldgen/structure_set/archive.json")) {
            set = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        assertTrue(set.contains("\"spacing\": " + GenerationArming.SPACING));
        assertTrue(set.contains("\"separation\": " + GenerationArming.SEPARATION));
        assertTrue(set.contains("random_spread"));
        // A building of radius REACH (6 chunks = 96 blocks) covers max_distance_from_center 80.
        assertTrue(GenerationArming.REACH * 16 >= 80);
        assertTrue(GenerationArming.SPACING - GenerationArming.SEPARATION + 2 * GenerationArming.REACH
                <= GenerationArming.SPACING);
    }

    @Test
    void kindsMatchTheirTemplates() {
        assertEquals(ArchiveKind.LIBRARY, ArchiveKind.byLootTable("violetarchive:archive/vault"));
        assertEquals(ArchiveKind.TOWER, ArchiveKind.byLootTable("violetarchive:archive/tower"));
        assertEquals(ArchiveKind.LIBRARY, ArchiveKind.bySlot((byte) 1));
        assertEquals(ArchiveKind.TOWER, ArchiveKind.bySlot((byte) 2));
        assertEquals(ArchiveKind.TOWER, ArchiveKind.byStructure("violetarchive:tower"));
        // The library watcher sits ~29 blocks from the vault chest (31,4,16 vs 2,3,16);
        // StructureNbtTest checks the range against the template itself.
        assertTrue(ArchiveKind.LIBRARY.pairRange() >= Math.sqrt(29 * 29 + 1) + 1);
        assertTrue(ArchiveKind.TOWER.pairRange() >= 3);
    }

    @Test
    void shardDropsFollowTheConfig() {
        StructureConfig config = StructureConfig.defaults();
        for (int roll = 0; roll < 100; roll++) {
            int watcher = KeyKeeper.shardCount(ArchiveKind.LIBRARY, config, roll);
            assertTrue(watcher >= 2 && watcher <= 3);
            assertEquals(1, KeyKeeper.shardCount(ArchiveKind.TOWER, config, roll));
        }
        assertEquals(2, KeyKeeper.shardCount(ArchiveKind.LIBRARY, config, 0));
        assertEquals(3, KeyKeeper.shardCount(ArchiveKind.LIBRARY, config, 1));
    }
}
